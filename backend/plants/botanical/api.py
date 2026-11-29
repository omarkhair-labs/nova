"""Authenticated global taxonomy search and attributed botanical reference fields."""
from urllib.parse import quote, urlencode

from django.conf import settings
from django.core import signing
from django.db.models import Exists, OuterRef
from django.http import FileResponse, Http404
from django.urls import reverse
from rest_framework.permissions import AllowAny, IsAuthenticated
from rest_framework.response import Response
from rest_framework.views import APIView

from plants.models import BotanicalSpecies, CareGuideVersion

from .models import (
    BotanicalDistribution, BotanicalFact, BotanicalFamilyClassification, BotanicalIdentityMatch, BotanicalMedia, BotanicalTaxon,
)
from .resolution import active_release, catalog_links
from .search import search_taxa
from .taxonomy import WCVP_DOI, normalize_name

CURSOR_SALT = "plantupia-taxonomy-search"
CACHE_HEADERS = {"Cache-Control": "private, no-store"}
CLASSIFICATION_RANKS = ("kingdom", "phylum", "class", "order", "family", "genus")


def taxonomy_summary(taxon, release, matched=None, higher=None):
    classification = {
        "source": "Royal Botanic Gardens, Kew",
        "identifier": str(taxon.source_id),
        "ipni": taxon.ipni,
        "url": "https://powo.science.kew.org/taxon/urn:lsid:ipni.org:names:" + quote(taxon.powo)
        if taxon.powo else "https://powo.science.kew.org/results?" + urlencode({"q": taxon.name}),
        "source_version": release.version,
        "license_url": release.license_url,
        "attribution": release.attribution,
        "dataset_url": WCVP_DOI if release.version == "wcvp-16" else release.source_url,
        "genus": taxon.genus,
        "family": taxon.family,
        "parent_identifier": str(taxon.parent_id) if taxon.parent_id else "",
        "authorship": taxon.authors,
    }
    kew = {"source": classification["source"], "url": classification["url"], "license_url": release.license_url}
    rank_sources = {rank: kew for rank in ("family", "genus") if classification[rank]}
    if matched and matched.state == "confirmed":
        classification["gbif_identifier"] = matched.external_id
        for rank, name in matched.evidence.get("classification", {}).items():
            if rank in {"kingdom", "phylum", "class", "order"}:
                classification[rank] = name
                rank_sources[rank] = {"source": "GBIF", "url": f"https://www.gbif.org/species/{matched.external_id}"}
        classification["higher_classification_source"] = "GBIF"
    if higher:
        classification.update(higher.ranks)
        classification["higher_classification_source"] = higher.attribution
        classification["higher_classification_url"] = higher.source_url
        classification["higher_classification_license_url"] = higher.license_url
        classification["higher_classification_version"] = higher.source_version
        classification["wfo_identifier"] = higher.external_id
        rank_sources.update({rank: {"source": higher.attribution, "url": higher.source_url,
                                    "license_url": higher.license_url} for rank in higher.ranks})
    classification["rank_sources"] = rank_sources
    return classification


def public_photo(asset, request):
    if asset is None:
        return None
    def url(width):
        route = reverse("plantupia-botanical-media", kwargs={"digest": asset.sha256, "width": width})
        return settings.BOTANICAL_CDN_BASE + route if settings.BOTANICAL_CDN_BASE else request.build_absolute_uri(route)

    return {
        "url": url(960),
        "thumbnail_url": url(360),
        "variants": {str(width): url(width) for width in (160, 360, 960)},
        "attribution": asset.photographer,
        "license_url": asset.license_url,
        "source_url": asset.source_url,
        "identifier": f"{asset.provider}:{asset.provider_id}",
        "modifications": "Resized and converted to WebP by Plantupia",
    }


def catalog_context(items, release):
    ids = {taxon.source_id for taxon in items}
    guides = CareGuideVersion.objects.filter(species_id=OuterRef("pk"), published=True)
    species, _ = catalog_links(release, ids, BotanicalSpecies.objects.all()
                               .annotate(has_published_guide=Exists(guides)).prefetch_related("aliases"))
    photos = {row.source_id: row for row in BotanicalMedia.objects.filter(source_id__in=ids, primary=True)}
    names = {}
    for row in BotanicalFact.objects.filter(source_id__in=ids, field="common_name", state="sourced").order_by("language", "value", "id"):
        names.setdefault(row.source_id, []).append({"name": row.value, "language": row.language})
    return species, photos, names


def taxon_summary(taxon, release, request, context):
    species, photos, names = (mapping.get(taxon.source_id) for mapping in context)
    aliases = names or []
    if species:
        aliases = [{"name": alias.name, "language": alias.language} for alias in species.aliases.all()] + aliases
    aliases = list({(item["name"].casefold(), item["language"]): item for item in aliases}.values())
    common = next((item["name"] for item in aliases if item["language"] == "en"), "")
    return {
        "key": species.key if species else f"wcvp-{taxon.source_id}",
        "scientific_name": taxon.name,
        "common_name": (species.common_name if species else "") or common,
        "categories": species.categories if species else [],
        "taxonomy": taxonomy_summary(taxon, release),
        "photo": public_photo(photos, request) or (species.reference_photo if species else None) or None,
        "aliases": aliases[:30],
        "has_published_guide": bool(species and species.has_published_guide),
        "identity_basis": "reference_only",
    }


def taxon_details(taxon, release, request):
    result = taxon_summary(taxon, release, request, catalog_context([taxon], release))
    match = BotanicalIdentityMatch.objects.filter(
        release=release, source_id=taxon.source_id, provider="gbif", state="confirmed",
    ).first()
    higher = BotanicalFamilyClassification.objects.filter(release=release, family=taxon.family).first()
    result["taxonomy"] = taxonomy_summary(taxon, release, match, higher)
    result["scientific_synonyms"] = list(BotanicalTaxon.objects.filter(
        release=release, accepted_id=taxon.source_id, status__in=("Synonym", "Orthographic"),
    ).order_by("name").values_list("name", flat=True).distinct()[:30])
    fields = [
        {"field": field, "value": value, "source_url": result["taxonomy"]["url"],
         "license_url": release.license_url, "attribution": release.attribution,
         "source_version": release.version, "state": "sourced"}
        for field, value in (("native_range", taxon.range_text), ("lifeform", taxon.lifeform),
                             ("climate", taxon.climate)) if value
    ]
    fields.extend(BotanicalFact.objects.filter(source_id=taxon.source_id, state="sourced")
                  .order_by("field", "language", "id").values(
                      "field", "value", "language", "source_url", "license_url",
                      "attribution", "source_version", "state",
                  )[:60])
    result["knowledge"] = fields
    result["distribution"] = list(BotanicalDistribution.objects.filter(
        release=release, source_id=taxon.source_id,
    ).order_by("area_code").values("area_code", "area_name", "introduced", "extinct", "doubtful")[:300])
    return result


class BotanicalTaxonomyView(APIView):
    permission_classes = [IsAuthenticated]

    def get(self, request):
        query = request.query_params.get("q", "").strip()
        release = active_release()
        empty = {"results": [], "next_cursor": None, "release": release.version if release else None}
        if len(query) > 80:
            return Response({"q": ["Maximum search length is 80 characters."]}, status=400)
        if len(normalize_name(query)) < 3 or release is None:
            return Response(empty, headers=CACHE_HEADERS)
        token = request.query_params.get("cursor", "")
        if len(token) > 1024:
            return Response({"cursor": ["Invalid taxonomy cursor."]}, status=400)
        try:
            after = signing.loads(token, salt=CURSOR_SALT, max_age=3600) if token else None
            if after is not None and after[:2] != [release.version, normalize_name(query)]:
                raise signing.BadSignature("The search or release changed.")
        except signing.BadSignature:
            return Response({"cursor": ["The search cursor expired. Start the search again."]}, status=400)
        hits, next_cursor = search_taxa(release, query, after[2:] if after else None)
        data = catalog_context(hits, release)
        cursor = signing.dumps([release.version, normalize_name(query), *next_cursor], salt=CURSOR_SALT) if next_cursor else None
        return Response({**empty, "results": [taxon_summary(item, release, request, data) for item in hits],
                         "next_cursor": cursor}, headers=CACHE_HEADERS)


class BotanicalMediaView(APIView):
    permission_classes = [AllowAny]
    authentication_classes = []

    def get(self, request, digest, width):
        import re

        from .media import WIDTHS, botanical_storage

        if width not in WIDTHS or not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise Http404
        asset = BotanicalMedia.objects.filter(sha256=digest, primary=True, state="approved").first()
        key = asset.variants.get(str(width), {}).get("key") if asset else None
        if not key:
            raise Http404
        etag = '"' + key.rsplit("-", 1)[-1].removesuffix(".webp") + '"'
        headers = {"Cache-Control": "public, max-age=86400", "ETag": etag,
                   "Cross-Origin-Resource-Policy": "cross-origin"}
        if request.headers.get("If-None-Match") == etag:
            return Response(status=304, headers=headers)
        try:
            source = botanical_storage().open(key, "rb")
        except FileNotFoundError:
            raise Http404 from None
        response = FileResponse(source, content_type="image/webp", headers=headers)
        response["Content-Length"] = asset.variants[str(width)]["bytes"]
        return response
