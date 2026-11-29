"""Join a pinned World Flora Online classification to WCVP families."""
import csv
from collections import defaultdict
from io import TextIOWrapper
from zipfile import ZipFile

from django.db import transaction
from django.db.models import Count

from .enrichment import CC0
from .models import BotanicalFamilyClassification, BotanicalTaxon
from .taxonomy import ACCEPTED, SPECIES_RANK, normalize_name, sha256_file

WFO_VERSION = "2026-06"
WFO_URL = "https://zenodo.org/records/20782718"
WFO_SHA256 = "75f1ad1f371978c9e46f3044152c07ed276fe57be9fb9a15b3621b19cf231987"
ATTRIBUTION = "World Flora Online Consortium"
DISPLAYED_RANKS = {"kingdom", "phylum", "class", "order"}
BELOW_FAMILY = {
    "genus", "subgenus", "tribe", "subtribe", "subfamily", "species",
    "subspecies", "variety", "subvariety", "form", "subform", "section", "subsection",
    "series", "subseries", "infraspecific name",
}


def named_hierarchy(path):
    with ZipFile(path) as source:
        with TextIOWrapper(source.open("name.tsv"), encoding="utf-8-sig", newline="") as data:
            names = {
                row["ID"]: (row["rank"], row["scientificName"])
                for row in csv.DictReader(data, delimiter="\t")
                if row["rank"] and row["rank"] not in BELOW_FAMILY
            }
        with TextIOWrapper(source.open("taxon.tsv"), encoding="utf-8-sig", newline="") as data:
            tree = {row["ID"]: (row["nameID"], row["parentID"]) for row in csv.DictReader(data, delimiter="\t")
                    if row["nameID"] in names}
    families = defaultdict(list)
    for external_id, (name_id, parent_id) in tree.items():
        rank, family = names[name_id]
        if rank != "family":
            continue
        visited = {external_id}
        ranks = {}
        while parent_id in tree and parent_id not in visited:
            visited.add(parent_id)
            ancestor_name, parent_id = tree[parent_id]
            rank, name = names[ancestor_name]
            if rank in DISPLAYED_RANKS:
                ranks.setdefault(rank, name)
        if ranks.get("order"):
            families[normalize_name(family)].append((external_id, ranks))
    return families


def import_family_classification(path, release, apply=False):
    if sha256_file(path) != WFO_SHA256:
        raise ValueError("The archive checksum does not match World Flora Online 2026-06.")
    families = named_hierarchy(path)
    wcvp = BotanicalTaxon.objects.filter(
        release=release, rank=SPECIES_RANK, status=ACCEPTED,
    ).values("family").annotate(count=Count("id")).order_by("family")
    rows = []
    missing, ambiguous = [], []
    classified = 0
    for entry in wcvp:
        family = entry["family"]
        matches = families.get(normalize_name(family), [])
        if len(matches) != 1:
            (ambiguous if matches else missing).append(family)
            continue
        external_id, ranks = matches[0]
        rows.append(BotanicalFamilyClassification(
            release=release, family=family, external_id=external_id, source_version=WFO_VERSION, source_url=WFO_URL,
            archive_sha256=WFO_SHA256, license_url=CC0, attribution=ATTRIBUTION, ranks=ranks,
        ))
        classified += entry["count"]
    if not rows:
        raise ValueError("WFO and WCVP did not share any uniquely classified families.")
    if apply:
        with transaction.atomic():
            type(release).objects.select_for_update().get(pk=release.pk)
            BotanicalFamilyClassification.objects.filter(release=release).delete()
            BotanicalFamilyClassification.objects.bulk_create(rows)
    return {
        "taxonomy_release": release.version, "classification_version": WFO_VERSION, "classification_sha256": WFO_SHA256,
        "families_with_order": len(rows), "accepted_species_with_order": classified,
        "unmatched_families": missing, "ambiguous_families": ambiguous, "applied": apply,
    }
