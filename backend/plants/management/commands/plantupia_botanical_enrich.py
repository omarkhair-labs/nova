import json
from collections import Counter
from contextlib import contextmanager

from django.core.management.base import BaseCommand, CommandError
from django.db import connection
from django.db.models import Count
from django.utils import timezone

from plants.botanical.enrichment import store_common_names, store_gbif, wikidata_entity
from plants.botanical.media import approve_image, commons_candidates, inaturalist_candidates, qualify, recheck_license
from plants.botanical.models import BotanicalDistribution, BotanicalFact, BotanicalIdentityMatch, BotanicalMedia, BotanicalTaxon
from plants.botanical.providers import ProviderClient, ProviderUnavailable
from plants.botanical.resolution import active_release, exact_name_targets, get_accepted, link_catalog
from plants.botanical.taxonomy import ACCEPTED, SPECIES_RANK
from plants.models import BotanicalSpecies, CareGuideVersion


class Command(BaseCommand):
    help = "Link the existing catalog, run a bounded public-source batch, or audit botanical coverage."

    def add_arguments(self, parser):
        parser.add_argument("action", choices=["link", "run", "coverage", "approve", "audit"])
        parser.add_argument("--name", action="append", default=[])
        parser.add_argument("--area")
        parser.add_argument("--limit", type=int, default=12)
        parser.add_argument("--asset", type=int, action="append", default=[])
        parser.add_argument("--apply", action="store_true")
        parser.add_argument("--resume", action="store_true")
        parser.add_argument("--providers", choices=("all", "gbif", "inaturalist", "commons", "knowledge"), default="all")

    def handle(self, *args, **options):
        release = active_release()
        if release is None:
            raise CommandError("Activate a prepared WCVP release first.")
        if not 1 <= options["limit"] <= 50:
            raise CommandError("Choose a batch of 1–50 taxa.")
        action = options["action"]
        if action == "link":
            report = link_catalog(release, apply=options["apply"])
        elif action == "coverage":
            report = coverage(release)
        elif action == "approve":
            if not options["asset"]:
                raise CommandError("Provide inspected asset IDs to approve.")
            report = {"approved": []}
            for pk in options["asset"]:
                asset = BotanicalMedia.objects.get(pk=pk)
                taxon = get_accepted(release, asset.source_id)
                if taxon is None or taxon.source_id != asset.source_id:
                    raise CommandError(f"Asset {pk} is not on an active accepted species.")
                report["approved"].append(approve_image(pk, taxon).pk)
        elif action == "audit":
            with provider_job_lock():
                report = audit(options)
        else:
            with provider_job_lock():
                report = run_batch(release, options)
        self.stdout.write(json.dumps(report, ensure_ascii=False))


@contextmanager
def provider_job_lock():
    if connection.vendor != "postgresql":
        yield
        return
    with connection.cursor() as cursor:
        cursor.execute("SELECT pg_try_advisory_lock(%s)", [6013488520])
        if not cursor.fetchone()[0]:
            raise CommandError("Another botanical provider job is running. Retry on the next scheduled run.")
    try:
        yield
    finally:
        with connection.cursor() as cursor:
            cursor.execute("SELECT pg_advisory_unlock(%s)", [6013488520])


def selected_taxa(release, options):
    cap = options["limit"]
    if len(options["name"]) > cap:
        raise CommandError("Explicit names exceed the batch size.")
    if options["name"]:
        targets = {}
        for name in options["name"]:
            found = exact_name_targets(release, name)
            if len(found) != 1:
                raise CommandError(f"Expected one accepted WCVP species for {name!r}, found {len(found)}.")
            targets[found[0].source_id] = found[0]
        return list(targets.values())
    taxa = BotanicalTaxon.objects.filter(release=release, rank=SPECIES_RANK, status=ACCEPTED)
    if options["area"]:
        local = BotanicalDistribution.objects.filter(
            release=release, area_code=options["area"].upper(), extinct=False, doubtful=False,
        ).values("source_id")
        taxa = taxa.filter(source_id__in=local)
    else:
        curated = BotanicalSpecies.objects.filter(wcvp_id__isnull=False).values("wcvp_id")
        taxa = taxa.filter(source_id__in=curated)
    if options["resume"]:
        finished = BotanicalIdentityMatch.objects.filter(
            release=release, provider="job-" + options["providers"], state__in=["confirmed", "quarantine"],
        )
        taxa = taxa.exclude(source_id__in=finished.values("source_id"))
    return list(taxa.order_by("source_id")[:cap])


def run_batch(release, options):
    started = timezone.now()
    client = ProviderClient()
    counts = Counter()
    outcomes = []
    provider = options["providers"]
    for taxon in selected_taxa(release, options):
        job = "job-" + provider
        if options["resume"] and BotanicalIdentityMatch.objects.filter(
            release=release, source_id=taxon.source_id, provider=job, state="confirmed",
        ).exists():
            counts["already_processed"] += 1
            continue
        data = {"name": taxon.name, "source_id": taxon.source_id, "assets": []}
        try:
            if provider in {"all", "gbif"}:
                result = store_gbif(taxon, client)
                data["gbif"] = result.state
                counts["gbif_" + result.state] += 1
            entity = wikidata_entity(taxon, client) if provider in {"all", "commons", "knowledge"} else None
            if provider in {"all", "commons", "knowledge"}:
                data["wikidata"] = entity.get("id") if entity else None
                data["new_common_names"] = store_common_names(taxon, entity) if entity else 0
                counts["new_common_names"] += data["new_common_names"]
            if provider in {"all", "inaturalist"}:
                ingest_candidates(taxon, inaturalist_candidates(taxon, client), data, counts, client)
            if provider in {"all", "commons"}:
                ingest_candidates(taxon, commons_candidates(taxon, entity, client), data, counts, client)
            state = "retry" if data.get("gbif") == "retry" or any(
                row["state"] == "retry" for row in data["assets"]
            ) else "confirmed"
        except (ProviderUnavailable, ValueError, KeyError) as error:
            data["error"] = str(error)
            state = "retry" if isinstance(error, ProviderUnavailable) else "quarantine"
        BotanicalIdentityMatch.objects.update_or_create(
            release=release, source_id=taxon.source_id, provider=job,
            defaults={"state": state, "evidence": data},
        )
        counts["job_" + state] += 1
        outcomes.append(data)
        if state == "retry" and data.get("error"):
            break
    return {"release": release.version, "seconds": round((timezone.now() - started).total_seconds(), 2),
            "requests": client.requests, "received_bytes": client.bytes, "counts": dict(counts),
            "outcomes": outcomes}


def ingest_candidates(taxon, candidates, data, counts, client):
    for index, candidate in enumerate(candidates):
        if index >= 3:
            break
        asset = qualify(taxon, candidate, client)
        state = asset.state if asset.source_id == taxon.source_id else "duplicate_mapping"
        data["assets"].append({"id": asset.pk, "provider": asset.provider, "state": state})
        counts["media_" + state] += 1


def audit(options):
    output = []
    client = ProviderClient()
    assets = BotanicalMedia.objects.filter(state__in=["approved", "qualified"]).order_by("updated_at", "id")
    if options["asset"]:
        assets = assets.filter(pk__in=options["asset"])
    for asset in assets[:options["limit"]]:
        try:
            verified = recheck_license(asset, client)
        except (ProviderUnavailable, ValueError) as error:
            output.append({"asset": asset.pk, "state": "retry", "reason": str(error)})
            continue
        if not verified and options["apply"]:
            BotanicalMedia.objects.filter(pk=asset.pk).update(
                state="withdrawn", primary=False, reason="Current source no longer corroborates the recorded license.",
                updated_at=timezone.now(),
            )
        elif options["apply"]:
            BotanicalMedia.objects.filter(pk=asset.pk).update(updated_at=timezone.now())
        output.append({"asset": asset.pk, "state": "verified" if verified else "review_required"})
    return {"audit": output, "applied": options["apply"]}


def coverage(release):
    def grouped(qs, *fields):
        return list(qs.values(*fields).annotate(count=Count("pk")).order_by(*fields))
    assets = BotanicalMedia.objects.all()
    published = CareGuideVersion.objects.filter(published=True)
    return {
        **release.report, "release": release.version, "sha256": release.archive_sha256,
        "catalog_species": BotanicalSpecies.objects.count(),
        "linked_catalog_species": BotanicalSpecies.objects.exclude(wcvp_id__isnull=True).count(),
        "legacy_illustrated_species": BotanicalSpecies.objects.exclude(reference_photo={}).count(),
        "additional_illustrated_species": assets.filter(primary=True).values("source_id").distinct().count(),
        "media": grouped(assets, "provider", "state"),
        "resolution": grouped(BotanicalIdentityMatch.objects.filter(release=release), "provider", "state"),
        "facts": grouped(BotanicalFact.objects.filter(state="sourced"), "field", "language"),
        "sourced_native_range_species": BotanicalTaxon.objects.filter(
            release=release, status=ACCEPTED, rank=SPECIES_RANK,
        ).exclude(range_text="").count(),
        "reviewed_care_species": published.values("species_id").distinct().count(),
        "webp_variant_bytes": sum(variant["bytes"] for dictionary in assets.exclude(variants={}).values_list(
            "variants", flat=True,
        ).iterator() for variant in dictionary.values()),
    }
