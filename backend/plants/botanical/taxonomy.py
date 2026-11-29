"""Read the versioned Kew WCVP native archive without extracting its members."""
import csv
import hashlib
import re
import unicodedata
from collections import Counter
from contextlib import contextmanager
from io import TextIOWrapper
from itertools import islice
from zipfile import ZipFile

from django.db import connection, transaction
from django.db.models import Count

from .models import BotanicalDistribution, BotanicalRelease, BotanicalTaxon

WCVP_DOI = "https://doi.org/10.34885/egs6-cp24"
WCVP_V16_URL = "https://kew.iro.bl.uk/bitstreams/1ca7f4eb-3ae6-41b7-98ae-af55457af489/download"
WCVP_V16_SHA256 = "d32ea2b3a85e489b14e83bcc9eae7274532e1d113753f7be290d4b2dfde573fa"
WCVP_LICENSE = "https://creativecommons.org/licenses/by/3.0/"
ATTRIBUTION = "Rafaël Govaerts and WCVP reviewers · Royal Botanic Gardens, Kew"
SPECIES_RANK = "Species"
ACCEPTED = "Accepted"
SYNONYM = "Synonym"

NAME_SOURCE_FIELDS = (
    "plant_name_id", "accepted_plant_name_id", "parent_plant_name_id", "ipni_id", "powo_id",
    "taxon_name", "taxon_authors", "taxon_rank", "taxon_status", "family", "genus",
    "geographic_area", "lifeform_description", "climate_description",
)
NAME_FIELDS = (
    "source_id", "accepted_id", "parent_id", "ipni", "powo", "name", "normalized",
    "authors", "rank", "status", "family", "genus", "range_text", "lifeform", "climate",
)
DISTRIBUTION_FIELDS = ("locality_id", "source_id", "area_code", "area_name", "introduced", "extinct", "doubtful")
DISTRIBUTION_SOURCE_FIELDS = (
    "plant_locality_id", "plant_name_id", "area_code_l3", "area", "introduced", "extinct", "location_doubtful",
)


def normalize_name(value):
    value = unicodedata.normalize("NFKC", value).casefold()
    return " ".join(re.sub(r"(?<=\s)x(?=\s|$)", "×", value).split())


def sha256_file(path):
    with open(path, "rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def positive_id(value):
    number = int(value)
    if not 0 < number <= 2**63 - 1:
        raise ValueError("Expected a positive WCVP ID")
    return number


def names(archive):
    with rows(archive, "wcvp_names.csv", NAME_SOURCE_FIELDS) as reader:
        for row in reader:
            (source, accepted, parent, ipni, powo, name, authors, rank, status,
             family, genus, geographic, lifeform, climate) = (row[field].strip() for field in NAME_SOURCE_FIELDS)
            if not (name and status):
                raise ValueError(f"Missing name or status on WCVP row {reader.line_num}")
            yield (
                positive_id(source), positive_id(accepted) if accepted else None,
                positive_id(parent) if parent else None, ipni, powo, name, normalize_name(name),
                authors, rank, status, family, genus, geographic, lifeform, climate,
            )


def distributions(archive):
    with rows(archive, "wcvp_distribution.csv", DISTRIBUTION_SOURCE_FIELDS) as reader:
        for row in reader:
            locality, source, code, name, introduced, extinct, doubtful = (
                row[field].strip() for field in DISTRIBUTION_SOURCE_FIELDS
            )
            if any(flag not in {"0", "1"} for flag in (introduced, extinct, doubtful)):
                raise ValueError(f"Invalid WCVP locality or flags on row {reader.line_num}")
            yield positive_id(locality), positive_id(source), code, name, introduced == "1", extinct == "1", doubtful == "1"


@contextmanager
def rows(archive, member, required):
    info = archive.getinfo(member)
    if info.file_size > 2_000_000_000:
        raise ValueError(f"Archive member exceeds the documented import limit: {member}")
    with TextIOWrapper(archive.open(info), encoding="utf-8-sig", newline="") as source:
        reader = csv.DictReader(source, delimiter="|", quoting=csv.QUOTE_NONE)
        if not set(required) <= set(reader.fieldnames or ()):
            raise ValueError(f"Missing columns in {member}")
        yield reader


def dry_run(archive_path):
    with ZipFile(archive_path) as archive:
        counts = Counter((row[8], row[9]) for row in names(archive))
        locality_count = sum(1 for _ in distributions(archive))
    return report_counts(counts, locality_count)


def report_counts(counts, locality_count):
    return {
        "names": sum(counts.values()),
        "accepted_species": counts.get((SPECIES_RANK, ACCEPTED), 0),
        "synonyms": sum(count for (_, status), count in counts.items() if status == SYNONYM),
        "distribution_rows": locality_count,
        "rank_status": [{"rank": rank, "status": status, "count": count}
                        for (rank, status), count in sorted(counts.items())],
    }


def insert_rows(model, fields, release_id, batch):
    if connection.vendor != "postgresql":
        model.objects.bulk_create(
            model(release_id=release_id, **dict(zip(fields, row))) for row in batch
        )
        return
    # Model metadata defines the identifiers. Values are transmitted through
    # psycopg's COPY adaptation, including Unicode and nulls.
    quote = connection.ops.quote_name
    columns = ", ".join(quote(field) for field in ("release_id", *fields))
    table = quote(model._meta.db_table)
    with connection.connection.cursor() as cursor, cursor.copy(f"COPY {table} ({columns}) FROM STDIN") as stream:
        for row in batch:
            stream.write_row((release_id, *row))


def import_archive(archive_path, release, batch_size, batch_limit=None):
    if release.prepared:
        return release.report
    remaining = batch_limit
    with ZipFile(archive_path) as archive:
        sections = (
            ("name_checkpoint", BotanicalTaxon, NAME_FIELDS, names),
            ("distribution_checkpoint", BotanicalDistribution, DISTRIBUTION_FIELDS, distributions),
        )
        for checkpoint, model, fields, reader in sections:
            offset = getattr(release, checkpoint)
            source = islice(reader(archive), offset, None)
            while remaining is None or remaining > 0:
                batch = list(islice(source, batch_size))
                if not batch:
                    break
                with transaction.atomic():
                    current = BotanicalRelease.objects.select_for_update().get(pk=release.pk)
                    if current.prepared or getattr(current, checkpoint) != offset:
                        raise ValueError("Another importer advanced this release. Resume using the saved checkpoint.")
                    insert_rows(model, fields, release.pk, batch)
                    offset += len(batch)
                    setattr(current, checkpoint, offset)
                    current.save(update_fields=[checkpoint])
                if remaining is not None:
                    remaining -= 1
            if remaining == 0:
                release.refresh_from_db()
                return {"prepared": False, "names": release.name_checkpoint,
                        "distribution_rows": release.distribution_checkpoint}

    with transaction.atomic():
        release = BotanicalRelease.objects.select_for_update().get(pk=release.pk)
        if release.prepared:
            return release.report
        report = inspect_release(release)
        if not report["accepted_species"] or not report["synonyms"]:
            raise ValueError("A release must contain accepted species and synonyms.")
        if report["names"] != release.name_checkpoint or report["distribution_rows"] != release.distribution_checkpoint:
            raise ValueError("Persisted records and checkpoints differ. Inspect this release before activation.")
        release.report = report
        release.prepared = True
        release.save(update_fields=["prepared", "report"])
    return report


def inspect_release(release):
    counts = {(r["rank"], r["status"]): r["count"] for r in BotanicalTaxon.objects.filter(release=release)
              .values("rank", "status").annotate(count=Count("pk")).order_by()}
    report = report_counts(counts, BotanicalDistribution.objects.filter(release=release).count())
    report["unclassified_distributions"] = BotanicalDistribution.objects.filter(release=release, area_code="").count()
    with connection.cursor() as cursor:
        cursor.execute("""
            SELECT count(*) FROM plants_botanicaltaxon AS synonym
            LEFT JOIN plants_botanicaltaxon AS target
              ON target.release_id = synonym.release_id AND target.source_id = synonym.accepted_id
            WHERE synonym.release_id = %s AND synonym.status = %s AND
              (target.id IS NULL OR target.status != %s)
        """, [release.pk, SYNONYM, ACCEPTED])
        report["unresolved_synonyms"] = cursor.fetchone()[0]
        cursor.execute("""
            SELECT count(*) FROM plants_botanicaltaxon AS child
            LEFT JOIN plants_botanicaltaxon AS parent
              ON parent.release_id = child.release_id AND parent.source_id = child.parent_id
            WHERE child.release_id = %s AND child.parent_id IS NOT NULL AND parent.id IS NULL
        """, [release.pk])
        report["unresolved_parents"] = cursor.fetchone()[0]
        cursor.execute("""
            SELECT count(*) FROM plants_botanicaldistribution AS distribution
            LEFT JOIN plants_botanicaltaxon AS taxon
              ON taxon.release_id = distribution.release_id AND taxon.source_id = distribution.source_id
            WHERE distribution.release_id = %s AND taxon.id IS NULL
        """, [release.pk])
        report["orphan_distributions"] = cursor.fetchone()[0]
    return report


@transaction.atomic
def activate_release(version):
    if connection.vendor == "postgresql":
        with connection.cursor() as cursor:
            cursor.execute("SELECT pg_advisory_xact_lock(%s)", [6013488516])
    target = BotanicalRelease.objects.select_for_update().get(version=version, prepared=True)
    BotanicalRelease.objects.filter(active=True).exclude(pk=target.pk).update(active=False)
    if not target.active:
        target.active = True
        target.save(update_fields=["active"])
    return target
