"""Import licensed starter reference metadata without publishing care advice."""
import json
from pathlib import Path

from django.db import migrations
from django.db.models import Exists, OuterRef


def import_catalog(apps, schema_editor):
    Species = apps.get_model("plants", "BotanicalSpecies")
    Alias = apps.get_model("plants", "BotanicalSpeciesAlias")
    Guide = apps.get_model("plants", "CareGuideVersion")
    db = schema_editor.connection.alias
    rows = json.loads((Path(__file__).parent / "data" / "consumer_botanical_references.json").read_text(encoding="utf-8"))
    species = Species.objects.using(db)
    published = Guide.objects.using(db).filter(species_id=OuterRef("pk"), published=True)
    for row in rows:
        name = row["scientific_name"]
        # Prefer existing reviewed records so their stable slugs, guide history
        # and personal species selections continue to refer to the same identity.
        matching = species.filter(scientific_name__iexact=name).annotate(
            has_guide=Exists(published),
        ).order_by("-has_guide", "pk").first()
        if matching is None:
            # A conflicting deployed slug belongs to another identity.
            key = row["key"]
            if species.filter(key=key).exists():
                key = f"gbif-{row['taxonomy']['identifier']}"
            matching, _ = species.get_or_create(key=key, defaults={"scientific_name": name})
            if matching.scientific_name.casefold() != name.casefold():
                continue
        matching.common_name = matching.common_name or row["common_name"]
        matching.categories = sorted(set(matching.categories) | set(row["categories"]))
        matching.taxonomy_reference = matching.taxonomy_reference or row["taxonomy"]
        matching.reference_photo = matching.reference_photo or row.get("photo", {})
        matching.save(
            using=db, update_fields=("common_name", "categories", "taxonomy_reference", "reference_photo"),
        )
        for alias in row.get("aliases", []):
            Alias.objects.using(db).get_or_create(species_id=matching.pk, **alias)


class Migration(migrations.Migration):
    dependencies = [("plants", "0040_consumer_catalog_and_spaces")]
    # Preserve identities if a person has selected one of the new rows.
    operations = [migrations.RunPython(import_catalog, migrations.RunPython.noop)]
