"""Read-only published botanical library. No customer choice is a verified identity."""
from django.conf import settings
from django.core import signing
from django.db.models import Exists, OuterRef, Q
from django.shortcuts import get_object_or_404
from rest_framework.permissions import IsAuthenticated
from rest_framework.response import Response
from rest_framework.views import APIView

from .models import BotanicalSpecies, CareGuideVersion
from .botanical.api import CLASSIFICATION_RANKS, public_photo, taxon_details
from .botanical.models import BotanicalFact, BotanicalMedia
from .botanical.resolution import active_release, get_accepted, global_source_id


CATEGORIES = frozenset((
    "indoor", "outdoor", "succulents", "cacti", "flowering", "trees",
    "herbs", "climbers", "ferns", "edible", "tropical",
))
ILLUSTRATED_CURSOR_SALT = "plantupia-illustrated-library"
COLLECTION_COVERS = {
    "indoor": "monstera-deliciosa", "outdoor": "bougainvillea-glabra", "succulents": "crassula-ovata",
    "cacti": "mammillaria-elongata", "flowering": "begonia-maculata", "trees": "jacaranda-mimosifolia",
    "herbs": "ocimum-basilicum", "climbers": "epipremnum-aureum", "ferns": "asplenium-nidus",
    "edible": "ficus-carica", "tropical": "delonix-regia",
}


def visible_species():
    published_guides = CareGuideVersion.objects.filter(species_id=OuterRef("pk"), published=True)
    approved_images = BotanicalMedia.objects.filter(source_id=OuterRef("wcvp_id"), primary=True)
    return (BotanicalSpecies.objects.annotate(has_published_guide=Exists(published_guides))
            .filter(Q(has_published_guide=True) | Q(taxonomy_reference__has_key="identifier") | Q(Exists(approved_images)))
            .order_by("scientific_name", "key"))


def species_summary(species, photo=None, sourced_names=()):
    return {
        "key": species.key,
        "scientific_name": species.scientific_name,
        "common_name": species.common_name or next((name["name"] for name in sourced_names if name["language"] == "en"), ""),
        "categories": species.categories,
        "taxonomy": species.taxonomy_reference,
        "photo": photo or species.reference_photo or None,
        "aliases": [
            {"name": alias.name, "language": alias.language}
            for alias in species.aliases.all()
        ] + list(sourced_names),
        "has_published_guide": species.has_published_guide,
        "identity_basis": "reference_only",
    }


class BotanicalSpeciesLibraryView(APIView):
    permission_classes = [IsAuthenticated]

    def get(self, request):
        query = request.query_params.get("q", "").strip()
        if len(query) > 80:
            return Response({"q": ["Maximum search length is 80 characters."]}, status=400)
        try:
            offset = int(request.query_params.get("offset", "0"))
        except (TypeError, ValueError):
            return Response({"offset": ["Use a non-negative integer offset."]}, status=400)
        if offset < 0 or offset > 100000:
            return Response({"offset": ["Offset out of range."]}, status=400)
        category = request.query_params.get("category", "")
        if category and category not in CATEGORIES:
            return Response({"category": ["Choose a valid plant category."]}, status=400)
        token = request.query_params.get("cursor", "")
        try:
            if len(token) > 1024 or (token and offset):
                raise signing.BadSignature("Invalid pagination request.")
            after = signing.loads(token, salt=ILLUSTRATED_CURSOR_SALT, max_age=3600) if token else None
            if after and after[:2] != [query, category]:
                raise signing.BadSignature("The search changed.")
        except signing.BadSignature:
            return Response({"cursor": ["The library cursor expired. Start the search again."]}, status=400)
        qs = visible_species()
        if category:
            # Indexable containment on PostgreSQL with a portable equivalent
            # for the local SQLite adapter. Category values are fixed slugs.
            from django.db import connection
            if connection.vendor == "postgresql":
                qs = qs.filter(categories__contains=[category])
            else:
                qs = qs.extra(where=[
                    "EXISTS (SELECT 1 FROM json_each(plants_botanicalspecies.categories) WHERE value = %s)"
                ], params=[category])
        if query:
            qs = qs.filter(
                Q(scientific_name__icontains=query)
                | Q(common_name__icontains=query)
                | Q(key__icontains=query)
                | Q(aliases__name__icontains=query)
                | Q(wcvp_id__in=BotanicalFact.objects.filter(
                    field="common_name", state="sourced", value__icontains=query,
                ).values("source_id"))
            ).distinct()
        if after:
            qs = qs.filter(Q(scientific_name__gt=after[2]) | Q(scientific_name=after[2], key__gt=after[3]))
        page_size = 25
        rows = list(qs.prefetch_related("aliases")[offset:offset + page_size + 1])
        next_offset = offset + page_size if len(rows) > page_size and not token else None
        next_cursor = None
        if len(rows) > page_size:
            last = rows[page_size - 1]
            next_cursor = signing.dumps([query, category, last.scientific_name, last.key], salt=ILLUSTRATED_CURSOR_SALT)
        source_ids = {item.wcvp_id for item in rows if item.wcvp_id}
        photos = {row.source_id: row for row in BotanicalMedia.objects.filter(source_id__in=source_ids, primary=True)}
        names = {}
        for fact in BotanicalFact.objects.filter(source_id__in=source_ids, field="common_name", state="sourced"):
            names.setdefault(fact.source_id, []).append({"name": fact.value, "language": fact.language})
        covers = {}
        if not (query or category or token or offset):
            covers = dict(BotanicalSpecies.objects.filter(key__in=COLLECTION_COVERS.values())
                          .exclude(reference_photo={}).values_list("key", "reference_photo"))
        return Response({
            "results": [species_summary(item, public_photo(photos.get(item.wcvp_id), request), names.get(item.wcvp_id, ()))
                        for item in rows[:page_size]],
            "next_offset": next_offset,
            "next_cursor": next_cursor,
            "collection_covers": {category: covers[key] for category, key in COLLECTION_COVERS.items() if key in covers},
            "global_taxonomy_available": active_release() is not None,
            "photo_identification_enabled": bool(
                settings.PLANTUPIA_LIVING_SYSTEMS_ENABLED and settings.PLANTUPIA_SPECIES_MODEL_DIR
            ),
            "notice": "Curated species names are reference only, not physical-plant verification.",
        }, headers={"Cache-Control": "private, no-store"})


class BotanicalSpeciesLibraryDetailView(APIView):
    permission_classes = [IsAuthenticated]

    def get(self, request, key):
        item = visible_species().prefetch_related("aliases").filter(key=key).first()
        source_id = item.wcvp_id if item else global_source_id(key)
        release = active_release() if source_id else None
        taxon = get_accepted(release, source_id)
        if item is None and taxon is None:
            item = get_object_or_404(visible_species(), key=key)
        if item is None and taxon is not None:
            item = visible_species().prefetch_related("aliases").filter(wcvp_id=taxon.source_id).first()
        guide = (CareGuideVersion.objects.filter(species=item, published=True)
                 .select_related("reviewer").order_by("-version").first()) if item is not None else None
        result = taxon_details(taxon, release, request) if taxon else {}
        if item is not None:
            taxonomy = result.get("taxonomy", {})
            aliases = result.get("aliases", [])
            common_name = result.get("common_name", "")
            result.update(species_summary(item, result.get("photo")))
            if taxon:
                result["taxonomy"] = {**item.taxonomy_reference, **taxonomy}
                old_taxonomy = item.taxonomy_reference
                if old_taxonomy.get("source", "").startswith("GBIF") and old_taxonomy.get("identifier"):
                    result["taxonomy"].setdefault("gbif_identifier", old_taxonomy["identifier"])
                if old_taxonomy.get("source") and old_taxonomy.get("url"):
                    for rank in CLASSIFICATION_RANKS:
                        if rank not in taxonomy and old_taxonomy.get(rank):
                            result["taxonomy"]["rank_sources"][rank] = {
                                "source": old_taxonomy["source"], "url": old_taxonomy["url"],
                            }
                result["common_name"] = result["common_name"] or common_name
                result["aliases"] = aliases
        from .guide_serialization import serialize_published_guide
        gallery = []
        if taxon:
            gallery = [public_photo(asset, request) for asset in BotanicalMedia.objects.filter(
                source_id=taxon.source_id, state="approved", primary=False,
            ).exclude(variants={}).order_by("id")[:6]]
        return Response({
            **result,
            "key": key,
            "guide": serialize_published_guide(guide) if guide else None,
            "gallery": gallery,
            "notice": "The species reference describes a type of plant. It does not identify an individual specimen.",
        }, headers={"Cache-Control": "private, no-store"})
