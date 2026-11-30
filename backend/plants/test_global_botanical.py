"""Contract regressions for the independently versioned botanical reference."""
import csv
from io import BytesIO, StringIO
from tempfile import TemporaryDirectory
from zipfile import ZipFile

from django.contrib.auth import get_user_model
from django.core.management import call_command
from django.test import TestCase, override_settings
from django.urls import reverse
from PIL import Image
from rest_framework.test import APIClient

from .botanical.enrichment import store_gbif
from .botanical.media import CC0, MediaCandidate, approve_image, qualify
from .botanical.models import BotanicalFact, BotanicalMedia, BotanicalRelease, BotanicalTaxon
from .botanical.resolution import active_release, get_accepted, link_catalog, materialize_species
from .botanical.taxonomy import (
    DISTRIBUTION_SOURCE_FIELDS, NAME_SOURCE_FIELDS, WCVP_LICENSE, normalize_name, sha256_file,
)
from .models import BotanicalSpecies, PlantUnit, Space


class GlobalBotanicalTests(TestCase):
    def setUp(self):
        self.owner = get_user_model().objects.create_user(username="taxonomy-owner", email="taxowner@example.test")
        self.space = Space.objects.create(owner=self.owner, name="Kitchen")
        self.foreign_space = Space.objects.create(
            owner=get_user_model().objects.create_user(username="taxonomy-other", email="taxother@example.test"), name="Outside",
        )
        self.client = APIClient()
        self.client.force_authenticate(self.owner)
        self.files = TemporaryDirectory()
        self.addCleanup(self.files.cleanup)

    def import_fixture(self, version, current_name):
        archive = self.files.name + "/" + version + ".zip"
        names = [
            {"plant_name_id": 801, "taxon_name": current_name, "taxon_rank": "Species",
             "taxon_status": "Accepted", "family": "Araceae", "genus": "Monstera", "ipni_id": "16323-2",
             "geographic_area": "From Mexico to Panama", "lifeform_description": "climber"},
            {"plant_name_id": 802, "taxon_name": "Philodendron pertusum", "taxon_rank": "Species",
             "taxon_status": "Synonym", "accepted_plant_name_id": 801, "family": "Araceae"},
        ]
        names.extend({"plant_name_id": 1000 + i, "taxon_name": f"Monstera alias {i:02d}",
                      "taxon_rank": "Species", "taxon_status": "Accepted"} for i in range(30))
        regions = [{"plant_locality_id": 901, "plant_name_id": 801, "area_code_l3": "PAN",
                    "area": "Panama", "introduced": 0, "extinct": 0, "location_doubtful": 0}]
        self.archive(archive, names, regions)
        flags = ["--release", version, "--archive", archive, "--sha256", sha256_file(archive)]
        call_command("plantupia_taxonomy", "dry-run", *flags, stdout=StringIO())
        self.assertFalse(BotanicalRelease.objects.filter(version=version).exists())
        call_command("plantupia_taxonomy", "import", *flags, "--batch-size", 5, "--batch-limit", 1, stdout=StringIO())
        release = BotanicalRelease.objects.get(version=version)
        self.assertEqual(release.name_checkpoint, 5)
        self.assertFalse(release.active)
        for _ in range(2):
            call_command("plantupia_taxonomy", "import", *flags, stdout=StringIO())
        release.refresh_from_db()
        self.assertEqual((release.report["names"], release.report["accepted_species"], release.report["synonyms"]),
                         (32, 31, 1))
        call_command("plantupia_taxonomy", "activate", "--release", version, stdout=StringIO())
        return release

    @staticmethod
    def archive(path, names, regions):
        with ZipFile(path, "w") as bundle:
            for member, columns, records in (
                ("wcvp_names.csv", NAME_SOURCE_FIELDS, names),
                ("wcvp_distribution.csv", DISTRIBUTION_SOURCE_FIELDS, regions),
            ):
                data = StringIO()
                writer = csv.DictWriter(data, fieldnames=columns, delimiter="|")
                writer.writeheader()
                writer.writerows(records)
                bundle.writestr(member, data.getvalue())

    def test_checkpoint_cursor_synonym_and_existing_collection_through_release_change(self):
        release = self.import_fixture("wcvp-contract-a", "Monstera deliciosa")
        catalog = BotanicalSpecies.objects.get(scientific_name="Monstera deliciosa")
        original_pk, original_key, original_photo = catalog.pk, catalog.key, catalog.reference_photo
        self.assertEqual(link_catalog(release, apply=True)["linked"], 1)
        self.assertEqual(link_catalog(release, apply=True)["already_linked"], 1)
        search = reverse("plantupia-library-taxonomy")
        match = self.client.get(search, {"q": "Philodendron per"}).data["results"]
        self.assertEqual([row["key"] for row in match], [original_key])
        self.assertEqual(self.client.get(search, {"q": "Mon%"}).data["results"], [])
        first = self.client.get(search, {"q": "Monstera"}).data
        next_page = self.client.get(search, {"q": "Monstera", "cursor": first["next_cursor"]}).data
        self.assertEqual((len(first["results"]), len(next_page["results"])), (25, 6))
        self.assertFalse({r["key"] for r in first["results"]} & {r["key"] for r in next_page["results"]})
        self.assertEqual(self.client.get(search, {"q": "other", "cursor": first["next_cursor"]}).status_code, 400)
        item_path = reverse("plantupia-library-species-detail", args=[original_key])
        profile = self.client.get(item_path).data
        self.assertEqual(profile["photo"], original_photo)
        self.assertEqual(profile["taxonomy"]["license_url"], WCVP_LICENSE)
        self.assertEqual(profile["taxonomy"]["rank_sources"]["genus"]["source"], "Royal Botanic Gardens, Kew")
        self.assertEqual(profile["taxonomy"]["rank_sources"]["order"]["source"], "GBIF")
        self.assertEqual(profile["distribution"][0]["area_code"], "PAN")
        self.assertIn("Philodendron pertusum", profile["scientific_synonyms"])
        create_path = reverse("plantupia-plants")
        rejected = self.client.post(create_path, {
            "space": str(self.foreign_space.pk), "label": "No write", "selected_species_key": "wcvp-1000",
        }, format="multipart")
        self.assertIn(rejected.status_code, [400, 403, 404])
        self.assertFalse(BotanicalSpecies.objects.filter(wcvp_id=1000).exists())
        plant = self.client.post(create_path, {
            "space": str(self.space.pk), "label": "Bonsai", "selected_species_key": "wcvp-1000",
        }, format="multipart")
        self.assertEqual(plant.status_code, 201, plant.data)
        linked = PlantUnit.objects.get(pk=plant.data["id"]).selected_species_id
        existing = PlantUnit.objects.create(space=self.space, label="My monstera", selected_species=catalog)
        self.import_fixture("wcvp-contract-b", "Monstera contract rename")
        self.assertEqual(self.client.get(search, {"q": "Monstera", "cursor": first["next_cursor"]}).status_code, 400)
        existing.refresh_from_db()
        self.assertEqual(existing.selected_species_id, original_pk)
        self.assertEqual(PlantUnit.objects.get(pk=plant.data["id"]).selected_species_id, linked)
        self.assertEqual(self.client.get(item_path).data["key"], original_key)
        call_command("plantupia_taxonomy", "rollback", "--release", release.version, stdout=StringIO())
        self.assertEqual(active_release().pk, release.pk)
        self.assertEqual(BotanicalRelease.objects.filter(prepared=True).count(), 2)
        legacy = self.client.get(reverse("plantupia-library-species")).data
        self.assertTrue(legacy["global_taxonomy_available"])
        self.assertTrue(legacy["collection_covers"]["indoor"]["license_url"])
        self.assertEqual(self.client.get(reverse("plantupia-library-species"), {
            "cursor": legacy["next_cursor"],
        }).status_code, 200)

    def test_attributed_photo_and_facts_separate_from_reviewed_guides(self):
        release = self.import_fixture("wcvp-media-test", "Monstera deliciosa")
        taxon = get_accepted(release, 1000)
        fact = dict(source_id=1000, field="common_name", language="ar", value="نبتة اختباريّة",
                    source_url="https://www.wikidata.org/wiki/Q1", license_url=CC0,
                    source_version="example", attribution="Wikidata contributors")
        BotanicalFact.objects.create(**fact, normalized=normalize_name(fact["value"]))
        result = self.client.get(reverse("plantupia-library-taxonomy"), {"q": "نبتة"}).data["results"]
        self.assertEqual(result[0]["key"], "wcvp-1000")
        self.assertIsNone(result[0]["photo"])
        candidate = {
            "provider": "inaturalist", "url": "https://static.inaturalist.org/photos/9/original.jpg",
            "source": "https://www.inaturalist.org/observations/8", "photographer": "Test fixture",
            "evidence": {"name": taxon.name},
        }

        class ImageClient:
            def image(self, _url):
                image = BytesIO()
                Image.new("RGB", (900, 720), "#546b52").save(image, "JPEG")
                return image.getvalue()

        storage = {"botanical": {"BACKEND": "django.core.files.storage.FileSystemStorage",
                                 "OPTIONS": {"location": self.files.name}}}
        with override_settings(STORAGES=storage):
            bad = qualify(taxon, MediaCandidate(provider_id="8", license_url="", **candidate), ImageClient())
            self.assertEqual(bad.state, "quarantine")
            candidate = MediaCandidate(provider_id="9", license_url=CC0, **candidate)
            asset = qualify(taxon, candidate, ImageClient())
            self.assertEqual(asset.state, "qualified")
            route = reverse("plantupia-botanical-media", args=[asset.sha256, 360])
            self.assertEqual(self.client.get(route).status_code, 404)
            approve_image(asset.pk, taxon)
            public = self.client.get(route)
            self.assertEqual(public.status_code, 200)
            self.assertEqual(public["Content-Type"], "image/webp")
            self.assertEqual(public["Cache-Control"], "public, max-age=86400")
            self.assertTrue(b"".join(public.streaming_content).startswith(b"RIFF"))
            self.assertEqual(self.client.get(route, HTTP_IF_NONE_MATCH=public["ETag"]).status_code, 304)
            secondary = BotanicalMedia.objects.create(
                source_id=taxon.source_id, provider="inaturalist", provider_id="10", sha256="a" * 64,
                photographer="Second test photographer", original_url=candidate.url, source_url=candidate.source,
                variants=asset.variants, license_url=CC0, state="qualified",
            )
            gallery_route = reverse("plantupia-botanical-media", args=[secondary.sha256, 360])
            self.assertEqual(self.client.get(gallery_route).status_code, 404)
            BotanicalMedia.objects.filter(pk=secondary.pk).update(state="approved")
            gallery_photo = self.client.get(gallery_route)
            self.assertEqual(gallery_photo.status_code, 200)
            self.assertTrue(b"".join(gallery_photo.streaming_content).startswith(b"RIFF"))
        detail = self.client.get(reverse("plantupia-library-species-detail", args=["wcvp-1000"])).data
        self.assertEqual(detail["photo"]["license_url"], CC0)
        self.assertEqual(detail["gallery"][0]["attribution"], "Second test photographer")
        self.assertEqual(detail["knowledge"][0]["state"], "sourced")
        self.assertIsNone(detail["guide"])
        self.assertEqual(BotanicalMedia.objects.filter(primary=True).count(), 1)

    def test_reclassified_external_identifier_reuses_the_existing_species(self):
        release = self.import_fixture("wcvp-id-test", "Monstera deliciosa")
        link_catalog(release, apply=True)
        holder = BotanicalSpecies.objects.get(wcvp_id=801)
        plant = PlantUnit.objects.create(space=self.space, label="Established plant", selected_species=holder)
        accepted = BotanicalTaxon.objects.create(
            release=release, source_id=889, name="Monstera accepted name", normalized="monstera accepted name",
            family="Araceae", rank="Species", status="Accepted",
        )
        BotanicalTaxon.objects.filter(release=release, source_id=801).update(status="Synonym", accepted_id=889)
        profile = self.client.get(reverse("plantupia-library-taxonomy"), {"q": "Monstera accepted name"}).data
        self.assertEqual(profile["results"][0]["key"], holder.key)
        self.assertEqual(materialize_species(accepted).pk, holder.pk)
        self.assertFalse(BotanicalSpecies.objects.filter(wcvp_id=889).exists())
        plant.refresh_from_db()
        self.assertEqual(plant.selected_species_id, holder.pk)

    def test_gbif_ambiguous_external_identity_is_quarantined(self):
        release = self.import_fixture("wcvp-gbif-test", "Monstera deliciosa")
        taxon = BotanicalTaxon.objects.get(release=release, source_id=801)

        class MatchClient:
            def json(self, _url, **_params):
                return {
                    "usage": {"key": "2868241", "canonicalName": "Monstera deliciosa", "rank": "SPECIES",
                              "status": "ACCEPTED"},
                    "diagnostics": {"matchType": "EXACT", "confidence": 100,
                                    "alternatives": [{"usage": {"key": "999"}, "diagnostics": {"matchType": "EXACT"}}]},
                    "classification": [{"rank": "KINGDOM", "name": "Plantae"},
                                       {"rank": "FAMILY", "name": "Araceae"}],
                }
        self.assertEqual(store_gbif(taxon, MatchClient()).state, "quarantine")
