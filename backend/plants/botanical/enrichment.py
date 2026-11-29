"""Provider evidence and knowledge enrichment, separate from approved care guides."""
from django.db import transaction

from .models import BotanicalFact, BotanicalIdentityMatch
from .providers import ProviderUnavailable
from .taxonomy import normalize_name

GBIF_MATCH = "https://api.gbif.org/v2/species/match"
WIKIDATA = "https://www.wikidata.org/w/api.php"
CC0 = "https://creativecommons.org/publicdomain/zero/1.0/"


def check_gbif(taxon, client):
    payload = client.json(GBIF_MATCH, scientificName=taxon.name, kingdom="Plantae", rank="SPECIES",
                          strict="true", verbose="true", **({"family": taxon.family} if taxon.family else {}))
    usage = payload.get("usage") or {}
    diagnostic = payload.get("diagnostics") or {}
    classification = {item["rank"].lower(): item["name"] for item in payload.get("classification", [])}
    key = str(usage.get("key") or "")
    alternatives = [
        alternative for alternative in diagnostic.get("alternatives", [])
        if (alternative.get("diagnostics") or {}).get("matchType") == "EXACT"
    ]
    confirmed = (
        bool(key) and diagnostic.get("matchType") == "EXACT" and diagnostic.get("confidence") == 100
        and usage.get("rank") == "SPECIES" and usage.get("status") == "ACCEPTED"
        and not payload.get("synonym") and classification.get("kingdom") == "Plantae"
        and normalize_name(usage.get("canonicalName") or "") == taxon.normalized
        and (not taxon.family or classification.get("family", "").casefold() == taxon.family.casefold())
        and not alternatives
    )
    return key, confirmed, {
        "name": taxon.name, "usage": usage, "classification": classification,
        "match_type": diagnostic.get("matchType"), "confidence": diagnostic.get("confidence"),
        "alternatives": [item.get("usage") for item in alternatives[:10]],
        "source": GBIF_MATCH,
    }


def store_gbif(taxon, client):
    matched = BotanicalIdentityMatch.objects.filter(release=taxon.release, source_id=taxon.source_id,
                                                    provider="gbif", state="confirmed").first()
    if matched:
        return matched
    try:
        external_id, confirmed, evidence = check_gbif(taxon, client)
    except ProviderUnavailable as error:
        return BotanicalIdentityMatch.objects.update_or_create(
            release=taxon.release, source_id=taxon.source_id, provider="gbif",
            defaults={"state": "retry", "evidence": {"reason": str(error)}},
        )[0]
    duplicate = bool(external_id and BotanicalIdentityMatch.objects.filter(
        release=taxon.release, provider="gbif", external_id=external_id, state="confirmed",
    ).exclude(source_id=taxon.source_id).exists())
    if duplicate:
        evidence["reason"] = "External identifier already maps to another taxon in this release."
    state = "confirmed" if confirmed and not duplicate else "quarantine"
    return BotanicalIdentityMatch.objects.update_or_create(
        release=taxon.release, source_id=taxon.source_id, provider="gbif",
        defaults={"external_id": external_id, "state": state, "evidence": evidence},
    )[0]


def wikidata_entity(taxon, client):
    search = client.json(WIKIDATA, action="wbsearchentities", search=taxon.name, language="en",
                         type="item", limit=5, format="json").get("search", [])
    if not search:
        return None
    identifiers = "|".join(row["id"] for row in search if row.get("id"))
    payload = client.json(WIKIDATA, action="wbgetentities", ids=identifiers, props="claims|info",
                          format="json").get("entities", {})
    confirmed = [
        entity for entity in payload.values() if any(
            isinstance(name, str) and normalize_name(name) == taxon.normalized
            for name in property_values(entity, "P225")
        )
    ]
    return confirmed[0] if len(confirmed) == 1 else None


def property_values(entity, code):
    return [
        claim.get("mainsnak", {}).get("datavalue", {}).get("value")
        for claim in entity.get("claims", {}).get(code, []) if claim.get("rank") != "deprecated"
    ]


@transaction.atomic
def store_common_names(taxon, entity):
    entity_id = entity["id"]
    version = str(entity["lastrevid"])
    source = f"https://www.wikidata.org/w/index.php?title={entity_id}&oldid={version}"
    BotanicalFact.objects.filter(
        source_id=taxon.source_id, field="common_name", attribution="Wikidata contributors",
        source_url__startswith=f"https://www.wikidata.org/w/index.php?title={entity_id}&oldid=", state="sourced",
    ).exclude(source_version=version).update(state="withdrawn")
    count = 0
    for name in property_values(entity, "P1843"):
        if not isinstance(name, dict) or name.get("language") not in {"en", "ar"}:
            continue
        value = name.get("text", "").strip()
        if not value or len(value) > 180:
            continue
        _, created = BotanicalFact.objects.get_or_create(
            source_id=taxon.source_id, field="common_name", language=name["language"],
            value=value, source_url=source, defaults={
                "normalized": normalize_name(value), "license_url": CC0,
                "attribution": "Wikidata contributors", "source_version": version,
            },
        )
        count += int(created)
    return count
