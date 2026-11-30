"""Resolve active WCVP names without modifying established Plantupia identities."""
import re

from django.db import transaction

from .models import BotanicalIdentityMatch, BotanicalRelease, BotanicalTaxon
from .taxonomy import ACCEPTED, SPECIES_RANK, SYNONYM, normalize_name

REFERENCE_STATUS = (ACCEPTED, SYNONYM, "Orthographic")
GLOBAL_KEY = re.compile(r"wcvp-([1-9][0-9]{0,17})")


def active_release():
    return BotanicalRelease.objects.filter(active=True).first()


def global_source_id(key):
    match = GLOBAL_KEY.fullmatch(key)
    return int(match[1]) if match else None


def accepted_id(taxon):
    return taxon.source_id if taxon.status == ACCEPTED else taxon.accepted_id


def get_accepted(release, source_id):
    if not release or not source_id:
        return None
    source = BotanicalTaxon.objects.filter(release=release, source_id=source_id, status__in=REFERENCE_STATUS).first()
    if source is None:
        return None
    if source.status == ACCEPTED:
        return source if source.rank == SPECIES_RANK else None
    return BotanicalTaxon.objects.filter(
        release=release, source_id=source.accepted_id, status=ACCEPTED, rank=SPECIES_RANK,
    ).first()


def exact_name_targets(release, name, family=""):
    staged = BotanicalTaxon.objects.filter(
        release=release, normalized=normalize_name(name), status__in=REFERENCE_STATUS,
    )
    if family:
        staged = staged.filter(family__iexact=family)
    ids = {accepted_id(taxon) for taxon in staged}
    return list(BotanicalTaxon.objects.filter(
        release=release, source_id__in=ids, status=ACCEPTED, rank=SPECIES_RANK,
    ).order_by("source_id"))


def catalog_links(release, source_ids, species):
    direct = {row.wcvp_id: row for row in species.filter(wcvp_id__in=source_ids)}
    synonyms = dict(BotanicalTaxon.objects.filter(
        release=release, accepted_id__in=source_ids - direct.keys(), status__in=REFERENCE_STATUS[1:],
        source_id__in=species.exclude(wcvp_id__isnull=True).values("wcvp_id"),
    ).values_list("source_id", "accepted_id"))
    historical = {}
    for row in species.filter(wcvp_id__in=synonyms.keys()):
        historical.setdefault(synonyms[row.wcvp_id], []).append(row)
    matches = {**direct, **{target: rows[0] for target, rows in historical.items() if len(rows) == 1}}
    return matches, {target for target, rows in historical.items() if len(rows) > 1}


def source_candidates(release, species):
    # Bypass ambiguous identity guesses and keep the old data authoritative.
    names = [species.scientific_name]
    if isinstance(species.taxonomy_reference.get("accepted_name"), str):
        names.append(species.taxonomy_reference["accepted_name"])
    family = species.taxonomy_reference.get("family", "")
    return {t.source_id: t for name in names for t in exact_name_targets(release, name, family)}


@transaction.atomic
def link_catalog(release, apply=False):
    from plants.models import BotanicalSpecies
    catalog = BotanicalSpecies.objects.exclude(taxonomy_reference={}).order_by("id")
    counts = {"linked": 0, "already_linked": 0, "ambiguous": 0, "unmatched": 0}
    respective = []
    for species in catalog:
        if species.wcvp_id:
            counts["already_linked"] += 1
            continue
        candidates = source_candidates(release, species)
        respective.append((species, list(candidates)))
    occurrences = {}
    for species, candidates in respective:
        for source_id in candidates:
            occurrences.setdefault(source_id, []).append(species.pk)
    for species, candidates in respective:
        if not candidates:
            state = "unmatched"
        elif (len(candidates) != 1 or len(occurrences[candidates[0]]) > 1
              or BotanicalSpecies.objects.filter(wcvp_id=candidates[0]).exists()):
            state = "ambiguous"
        else:
            state = "linked"
            if apply:
                BotanicalSpecies.objects.filter(pk=species.pk, wcvp_id__isnull=True).update(wcvp_id=candidates[0])
        counts[state] += 1
        if state != "linked" and apply:
            # This input key is a Plantupia primary key, not a WCVP identifier.
            BotanicalIdentityMatch.objects.update_or_create(
                release=release, source_id=species.pk, provider="plantupia",
                defaults={"state": "quarantine", "evidence": {
                    "key": species.key, "scientific_name": species.scientific_name,
                    "reason": state, "candidates": candidates,
                }},
            )
    return counts


def materialize_species(taxon):
    from plants.models import BotanicalSpecies
    links, conflicts = catalog_links(taxon.release, {taxon.source_id}, BotanicalSpecies.objects.all())
    if conflicts:
        raise ValueError("Several existing species references resolve here. This match needs review before it can be added.")
    if taxon.source_id in links:
        return links[taxon.source_id]
    lifeform = set(taxon.lifeform.casefold().split())
    climate = set(taxon.climate.casefold().split())
    categories = []
    if "tree" in lifeform:
        categories.append("trees")
    if lifeform & {"climber", "climbing", "liana"}:
        categories.append("climbers")
    if lifeform & {"succulent", "semisucculent"}:
        categories.append("succulents")
    if taxon.family == "Cactaceae":
        categories.append("cacti")
    if "tropical" in climate:
        categories.append("tropical")
    species, _ = BotanicalSpecies.objects.get_or_create(
        wcvp_id=taxon.source_id,
        defaults={"key": f"wcvp-{taxon.source_id}", "scientific_name": taxon.name, "categories": categories},
    )
    return species
