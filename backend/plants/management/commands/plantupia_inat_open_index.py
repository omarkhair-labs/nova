"""Bulk exact species crosswalk from the official iNaturalist open-data taxonomy."""
import csv
import gzip
import json
from datetime import date
from pathlib import Path

from django.core.management.base import BaseCommand, CommandError
from django.db import connection, transaction

from plants.botanical.models import BotanicalIdentityMatch, BotanicalRelease
from plants.botanical.resolution import active_release
from plants.botanical.taxonomy import normalize_name, positive_id, sha256_file

SOURCE = "https://inaturalist-open-data.s3.amazonaws.com/taxa.csv.gz"
PLANTAE_ID = "47126"
PROVIDER = "inat-open"


class Command(BaseCommand):
    help = "Stage official iNaturalist taxa.csv.gz and map unambiguous exact names without species API calls."

    def add_arguments(self, parser):
        parser.add_argument("--archive", required=True, type=Path)
        parser.add_argument("--snapshot", required=True, type=date.fromisoformat)
        parser.add_argument("--sha256", required=True)
        parser.add_argument("--release")
        parser.add_argument("--apply", action="store_true")

    def handle(self, *args, **options):
        if connection.vendor != "postgresql":
            raise CommandError("The bulk iNaturalist crosswalk requires PostgreSQL.")
        version = options["release"]
        release = BotanicalRelease.objects.filter(version=version, prepared=True).first() if version else active_release()
        if release is None:
            raise CommandError("Specify a prepared WCVP release or activate one first.")
        archive = options["archive"]
        try:
            checksum = sha256_file(archive)
            if checksum != options["sha256"]:
                raise ValueError(f"iNaturalist archive checksum mismatch. Found {checksum}.")
            report = crosswalk(archive, release, options["snapshot"].isoformat(), checksum, options["apply"])
        except (OSError, ValueError, KeyError) as error:
            raise CommandError(str(error)) from error
        self.stdout.write(json.dumps(report))


def active_species(path):
    with gzip.open(path, "rt", encoding="utf-8-sig", newline="") as data:
        reader = csv.DictReader(data, delimiter="\t", quoting=csv.QUOTE_NONE)
        if not {"taxon_id", "ancestry", "rank", "name", "active"} <= set(reader.fieldnames or ()):
            raise ValueError("Missing an official iNaturalist taxa column.")
        for row in reader:
            if (row["rank"] == "species" and row["active"].lower() in {"1", "t", "true"}
                    and PLANTAE_ID in row["ancestry"].split("/")):
                name = normalize_name(row["name"])
                if not name or len(name) > 240:
                    raise ValueError(f"Invalid iNaturalist name on row {reader.line_num}.")
                yield positive_id(row["taxon_id"]), name


@transaction.atomic
def crosswalk(path, release, snapshot, checksum, apply):
    with connection.cursor() as cursor:
        if apply:
            BotanicalRelease.objects.select_for_update().get(pk=release.pk)
        cursor.execute("""
            CREATE TEMP TABLE plantupia_inat_stage (
                external_id bigint PRIMARY KEY, normalized varchar(240) NOT NULL
            ) ON COMMIT DROP
        """)
        with connection.connection.cursor() as psycopg_cursor:
            with psycopg_cursor.copy("COPY plantupia_inat_stage FROM STDIN") as output:
                for row in active_species(path):
                    output.write_row(row)
        cursor.execute("ANALYZE plantupia_inat_stage")
        cursor.execute("""
            CREATE TEMP TABLE plantupia_inat_hits ON COMMIT DROP AS
            SELECT local.source_id, external.external_id,
                   count(*) OVER (PARTITION BY external.external_id) AS wcvp_candidates,
                   count(*) OVER (PARTITION BY local.source_id) AS inat_candidates
              FROM plantupia_inat_stage AS external
              JOIN plants_botanicaltaxon AS local
                ON local.release_id = %s AND local.normalized = external.normalized
               AND local.rank = 'Species' AND local.status = 'Accepted'
        """, [release.pk])
        cursor.execute("""
            SELECT (SELECT count(*) FROM plantupia_inat_stage),
                   count(DISTINCT external_id),
                   count(DISTINCT source_id) FILTER (WHERE wcvp_candidates = 1 AND inat_candidates = 1),
                   count(DISTINCT source_id) FILTER (WHERE wcvp_candidates > 1 OR inat_candidates > 1)
            FROM plantupia_inat_hits
        """)
        species, candidates, confirmed, ambiguous = cursor.fetchone()
        if not confirmed:
            raise ValueError("No exact accepted matches. Check the archive and selected taxonomy.")
        if apply:
            BotanicalIdentityMatch.objects.filter(release=release, provider=PROVIDER).delete()
            cursor.execute("""
                INSERT INTO plants_botanicalidentitymatch
                    (release_id, source_id, provider, external_id, state, evidence, updated_at)
                SELECT %s, source_id, %s,
                       CASE WHEN bool_and(wcvp_candidates = 1 AND inat_candidates = 1)
                            THEN min(external_id)::text ELSE '' END,
                       CASE WHEN bool_and(wcvp_candidates = 1 AND inat_candidates = 1)
                            THEN 'confirmed' ELSE 'quarantine' END,
                       jsonb_build_object('source', %s::text, 'snapshot', %s::text, 'sha256', %s::text,
                                          'identity_basis', 'exact accepted scientific name',
                                          'candidate_ids', jsonb_agg(external_id ORDER BY external_id)),
                       CURRENT_TIMESTAMP
                  FROM plantupia_inat_hits GROUP BY source_id
            """, [release.pk, PROVIDER, SOURCE, snapshot, checksum])
    return {"release": release.version, "snapshot": snapshot, "sha256": checksum, "applied": apply,
            "active_inaturalist_plant_species": species, "inaturalist_without_exact_wcvp": species - candidates,
            "confirmed_wcvp_species": confirmed, "ambiguous_wcvp_species": ambiguous}
