"""Read-only published botanical library. No customer choice is a verified identity."""
from django.conf import settings
from django.db.models import Exists, OuterRef, Q
from django.shortcuts import get_object_or_404
from rest_framework.permissions import IsAuthenticated
from rest_framework.response import Response
from rest_framework.views import APIView

from .models import BotanicalSpecies, CareGuideVersion


CATEGORIES = frozenset((
    "indoor", "outdoor", "succulents", "cacti", "flowering", "trees",
    "herbs", "climbers", "ferns", "edible", "tropical",
))


def visible_species():
    published_guides = CareGuideVersion.objects.filter(species_id=OuterRef("pk"), published=True)
    return (BotanicalSpecies.objects.annotate(has_published_guide=Exists(published_guides))
            .filter(Q(has_published_guide=True) | Q(taxonomy_reference__has_key="identifier"))
            .order_by("scientific_name", "key"))


def species_summary(species):
    return {
        "key": species.key,
        "scientific_name": species.scientific_name,
        "common_name": species.common_name,
        "categories": species.categories,
        "taxonomy": species.taxonomy_reference,
        "photo": species.reference_photo or None,
        "aliases": [
            {"name": alias.name, "language": alias.language}
            for alias in species.aliases.all()
        ],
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
        if offset < 0 or offset > 10000:
            return Response({"offset": ["Offset out of range."]}, status=400)
        category = request.query_params.get("category", "")
        if category and category not in CATEGORIES:
            return Response({"category": ["Choose a valid plant category."]}, status=400)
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
            ).distinct()
        page_size = 25
        rows = list(qs.prefetch_related("aliases")[offset:offset + page_size + 1])
        next_offset = offset + page_size if len(rows) > page_size else None
        return Response({
            "results": [species_summary(item) for item in rows[:page_size]],
            "next_offset": next_offset,
            "photo_identification_enabled": bool(
                settings.PLANTUPIA_LIVING_SYSTEMS_ENABLED and settings.PLANTUPIA_SPECIES_MODEL_DIR
            ),
            "notice": "Curated species names are reference only, not physical-plant verification.",
        }, headers={"Cache-Control": "private, no-store"})


class BotanicalSpeciesLibraryDetailView(APIView):
    permission_classes = [IsAuthenticated]

    def get(self, request, key):
        item = get_object_or_404(visible_species().prefetch_related("aliases"), key=key)
        guide = (CareGuideVersion.objects.filter(species=item, published=True)
                 .select_related("reviewer").order_by("-version").first())
        from .guide_serialization import serialize_published_guide
        return Response({
            **species_summary(item),
            "guide": serialize_published_guide(guide) if guide else None,
            "notice": "The species reference describes a type of plant. It does not identify an individual specimen.",
        }, headers={"Cache-Control": "private, no-store"})
