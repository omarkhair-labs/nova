"""The consumer journeys use the existing authorized plant records and calendar."""
from datetime import timedelta

from django.contrib.auth import get_user_model
from django.test import TestCase
from django.urls import reverse
from django.utils import timezone
from rest_framework.test import APIClient

from .models import PlantEvent, PlantUnit, Space, SpaceMember


class ConsumerExperienceTests(TestCase):
    def setUp(self):
        user = get_user_model()
        self.owner = user.objects.create_user(username="consumer-owner", email="owner@example.test")
        self.other = user.objects.create_user(username="consumer-viewer", email="viewer@example.test")
        self.source = Space.objects.create(owner=self.owner, name="Kitchen")
        self.plant = PlantUnit.objects.create(space=self.source, label="Basil", placement_note="By the window")
        self.api = APIClient()
        self.api.force_authenticate(self.owner)

    def test_catalog_pages_categories_aliases_and_preserves_identity_basis(self):
        library = reverse("plantupia-library-species")
        first = self.api.get(library).data
        second = self.api.get(library, {"offset": first["next_offset"]}).data
        self.assertEqual(len(first["results"]), 25)
        self.assertFalse({r["key"] for r in first["results"]} & {r["key"] for r in second["results"]})
        ferns = self.api.get(library, {"category": "ferns"}).data["results"]
        self.assertGreater(len(ferns), 1)
        self.assertTrue(all("ferns" in row["categories"] for row in ferns))
        self.assertEqual(self.api.get(library, {"category": "invalid"}).status_code, 400)

        [row] = self.api.get(library, {"q": "Sansevieria trifasciata"}).data["results"]
        profile = self.api.get(reverse("plantupia-library-species-detail", args=[row["key"]])).data
        self.assertEqual(profile["scientific_name"], "Dracaena trifasciata")
        self.assertEqual(profile["identity_basis"], "reference_only")
        self.assertIsNone(profile["guide"])
        self.assertTrue(profile["photo"]["attribution"])
        self.assertTrue(profile["taxonomy"]["identifier"])
        created = self.api.post(reverse("plantupia-plants"), {
            "space": str(self.source.pk), "label": "My snake plant", "selected_species_key": row["key"],
        }, format="multipart")
        self.assertEqual(created.status_code, 201)
        self.assertEqual(created.data["identity_state"], "user_selected")

    def test_relocating_between_private_spaces_keeps_identity_and_history(self):
        created = self.api.post(reverse("plantupia-spaces"), {"name": "Side yard", "environment": "outdoor"})
        self.assertEqual(created.status_code, 201)
        self.assertEqual(created.data["environment"], "outdoor")
        target = created.data["id"]
        self.assertEqual(self.api.patch(reverse("plantupia-space-detail", args=[target]), {
            "environment": "invalid",
        }).status_code, 400)
        history = PlantEvent.objects.create(
            plant=self.plant, actor=self.owner, kind=PlantEvent.Kind.CARE,
            observed_at=timezone.now(), note="Watered",
        )
        path = reverse("plantupia-plant-relocate", args=[self.plant.pk])
        foreign = Space.objects.create(owner=self.other, name="Someone's yard")
        self.assertEqual(self.api.post(path, {"space": str(foreign.pk)}).status_code, 404)
        member = SpaceMember.objects.create(space_id=target, user=self.other)
        self.assertEqual(self.api.post(path, {"space": target}).status_code, 404)
        member.delete()
        moved = self.api.post(path, {"space": target})
        self.assertEqual(moved.status_code, 200)
        self.assertEqual(moved.data["id"], str(self.plant.pk))
        self.plant.refresh_from_db()
        self.assertEqual(str(self.plant.space_id), target)
        self.assertEqual(self.plant.placement_note, "")
        self.assertTrue(self.plant.events.filter(pk=history.pk).exists())
        self.assertEqual(self.api.post(path, {"space": target}).status_code, 200)
        self.assertEqual(self.plant.events.count(), 2)
        self.api.force_authenticate(self.other)
        self.assertEqual(self.api.post(path, {"space": str(foreign.pk)}).status_code, 404)

    def test_care_task_uses_existing_check_in_completion(self):
        path = reverse("plantupia-events", args=[self.plant.pk])
        now = timezone.now()
        due = timezone.localdate() + timedelta(days=1)
        body = {"kind": "task", "note": "Check the leaves", "observed_at": now.isoformat()}
        self.assertEqual(self.api.post(path, body, format="multipart").status_code, 400)
        planned = self.api.post(path, dict(body, follow_up_on=due.isoformat()), format="multipart")
        self.assertEqual(planned.status_code, 201)
        self.assertEqual(planned.data["evidence_type"], "reported")
        self.assertIsNone(planned.data["follow_up_completed_at"])
        event_id = planned.data["id"]
        calendar = reverse("plantupia-care-calendar-history")
        filters = {"from": due.isoformat(), "to": (due + timedelta(days=3)).isoformat()}
        self.assertEqual(self.api.get(calendar, filters).data["planned"][0]["title"], body["note"])
        self.api.force_authenticate(self.other)
        self.assertEqual(self.api.get(calendar, filters).data["planned"], [])
        self.api.force_authenticate(self.owner)
        snoozed = self.api.patch(reverse("plantupia-follow-up-date", args=[self.plant.pk, event_id]), {
            "follow_up_on": (due + timedelta(days=2)).isoformat(),
        })
        self.assertEqual(snoozed.status_code, 200)
        outcome = {
            "kind": "outcome", "note": "Completed: check the leaves", "follow_up_for": event_id,
            "observed_at": now.isoformat(),
        }
        self.assertEqual(self.api.post(path, outcome, format="multipart").status_code, 201)
        self.assertIsNotNone(PlantEvent.objects.get(pk=event_id).follow_up_completed_at)
        self.assertEqual(self.api.get(calendar, filters).data["planned"], [])
        self.assertIn(self.api.post(path, outcome, format="multipart").status_code, (400, 409))
