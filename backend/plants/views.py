"""Account-scoped API; possession of a plant ID never grants access."""
from datetime import date
from uuid import UUID

from django.db import transaction
from django.db.models import Case, DateField, OuterRef, Q, Subquery, Value, When
from django.shortcuts import get_object_or_404
from django.utils import timezone
from rest_framework import status
from rest_framework.permissions import IsAuthenticated
from rest_framework.parsers import MultiPartParser, FormParser
from rest_framework.response import Response
from rest_framework.views import APIView

from .calendar_time import calendar_zone
from .handovers import HandoverError, claim_handover, preview_handover
from .models import CareGuideVersion, PlantDiscussion, PlantEvent, PlantNickname, PlantUnit, Space, SpaceMember
from .serializers import (PlantCreateSerializer, PlantEventSerializer, PlantSerializer, PlantUpdateSerializer, PlantCoverPhotoUploadSerializer, SpaceCreateSerializer, SpaceSerializer, SpaceUpdateSerializer)
from .living_capture import capture_quality
from .media import sanitize_public_plant_photo
from .submissions import submit, save_submission_photo


def accessible_spaces(user):
    return Space.objects.filter(Q(owner=user) | Q(memberships__user=user)).distinct()


def accessible_plants(user):
    return PlantUnit.objects.filter(space__in=accessible_spaces(user)).select_related("space").prefetch_related("nicknames")


def can_record(user, plant):
    if plant.space.owner_id == user.pk:
        return True
    return SpaceMember.objects.filter(
        space=plant.space, user=user,
        role__in=[SpaceMember.Role.CARER, SpaceMember.Role.MANAGER]
    ).exists()


class PlantCareGuideView(APIView):
    permission_classes = [IsAuthenticated]

    def get(self, request, plant_id):
        plant = get_object_or_404(accessible_plants(request.user), pk=plant_id)
        # A company-verified physical plant has priority; a user-selected species
        # is ONLY a reference to general source-reviewed knowledge.
        species_id = plant.verified_species_id or plant.selected_species_id
        basis = ("staff_verified" if plant.verified_species_id else
                 "user_selected" if plant.selected_species_id else "unknown")
        guide = (CareGuideVersion.objects.filter(species_id=species_id, published=True)
                 .select_related("species").order_by("-version").first()) if species_id else None
        state = ("available" if guide and basis == "staff_verified" else
                 "general" if guide else "unverified")
        result = {
            "plant_id": str(plant.pk), "placement": plant.placement_note,
            "state": state, "identity_basis": basis,
            "identity_verified": basis == "staff_verified",
            "guide": None,
        }
        if guide:
            from .guide_serialization import serialize_published_guide
            result["guide"] = serialize_published_guide(guide)
        return Response(result, headers={"Cache-Control": "private, no-store"})


class SpacesView(APIView):
    permission_classes = [IsAuthenticated]

    def get(self, request):
        # Return create permissions in one lookup instead of one query per space.
        # A carer can log care but cannot necessarily add a planting unit.
        manager_space_ids = set(
            SpaceMember.objects.filter(
                user=request.user, role=SpaceMember.Role.MANAGER,
            ).values_list("space_id", flat=True)
        )
        shared_space_ids = set(
            SpaceMember.objects.filter(space__owner=request.user).values_list("space_id", flat=True)
        )
        return Response({
            "results": SpaceSerializer(
                accessible_spaces(request.user), many=True,
                context={"request": request, "manager_space_ids": manager_space_ids, "shared_space_ids": shared_space_ids},
            ).data
        })

    @transaction.atomic
    def post(self, request):
        # A signed-in person can start a space without an admin invitation.
        # Never accept an owner field from the request.
        serializer = SpaceCreateSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        space = serializer.save(owner=request.user)
        return Response(
            SpaceSerializer(space, context={"request": request}).data,
            status=status.HTTP_201_CREATED,
        )


class SpaceDetailView(APIView):
    """Owner/manager metadata only; plants and their private records are untouched."""
    permission_classes = [IsAuthenticated]

    @transaction.atomic
    def patch(self, request, space_id):
        writable_spaces = Space.objects.filter(
            Q(owner=request.user) |
            Q(memberships__user=request.user, memberships__role=SpaceMember.Role.MANAGER)
        ).distinct()
        space = get_object_or_404(writable_spaces, pk=space_id)
        serializer = SpaceUpdateSerializer(space, data=request.data, partial=True)
        serializer.is_valid(raise_exception=True)
        if not serializer.validated_data:
            return Response({"detail": "Choose a space detail to update."}, status=400)
        serializer.save()
        return Response(SpaceSerializer(space, context={"request": request}).data)


class PlantsView(APIView):
    permission_classes = [IsAuthenticated]

    def get(self, request):
        qs = accessible_plants(request.user)
        space_id = request.query_params.get("space")
        if space_id:
            qs = qs.filter(space_id=space_id)

        # Show verified activity rather than inventing a health score. Subqueries
        # keep this bounded when a commercial space has many planting units.
        latest = PlantEvent.objects.filter(plant_id=OuterRef("pk")).order_by(
            "-observed_at", "-created_at"
        )
        pending = PlantEvent.objects.filter(
            plant_id=OuterRef("pk"), follow_up_on__isnull=False,
            follow_up_completed_at__isnull=True,
        ).order_by("follow_up_on", "created_at")
        qs = qs.annotate(
            last_event_kind=Subquery(latest.values("kind")[:1]),
            last_event_at=Subquery(latest.values("observed_at")[:1]),
            next_follow_up_on=Case(
                When(is_active=True, then=Subquery(pending.values("follow_up_on")[:1])),
                default=Value(None), output_field=DateField(),
            ),
        )
        editable_space_ids = set(
            Space.objects.filter(
                Q(owner=request.user)
                | Q(
                    memberships__user=request.user,
                    memberships__role__in=[
                        SpaceMember.Role.CARER, SpaceMember.Role.MANAGER
                    ],
                )
            ).values_list("pk", flat=True)
        )
        return Response({
            "results": PlantSerializer(
                qs, many=True,
                context={
                    "request": request,
                    "editable_space_ids": editable_space_ids,
                },
            ).data
        })


    @transaction.atomic
    def post(self, request):
        serializer = PlantCreateSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        space_id = serializer.validated_data.pop("space")
        writable_spaces = Space.objects.filter(
            Q(owner=request.user)
            | Q(memberships__user=request.user, memberships__role=SpaceMember.Role.MANAGER)
        ).distinct()
        # 404 prevents disclosure of another customer's space.
        space = get_object_or_404(writable_spaces, pk=space_id)
        plant = serializer.save(space=space)
        return Response(
            PlantSerializer(
                plant,
                context={"request": request, "editable_space_ids": {space.pk}},
            ).data,
            status=status.HTTP_201_CREATED,
        )


class PlantDetailView(APIView):
    """Owner/manager only. A shared identity edit must retain its audit trail."""
    permission_classes = [IsAuthenticated]

    @transaction.atomic
    def patch(self, request, plant_id):
        writable_spaces = Space.objects.filter(
            Q(owner=request.user) |
            Q(memberships__user=request.user, memberships__role=SpaceMember.Role.MANAGER)
        ).distinct()
        plant = get_object_or_404(
            PlantUnit.objects.select_related("space").filter(space__in=writable_spaces),
            pk=plant_id,
        )
        serializer = PlantUpdateSerializer(plant, data=request.data, partial=True)
        serializer.is_valid(raise_exception=True)
        submitted = serializer.validated_data
        if not submitted:
            return Response({"detail": "Choose a plant detail to update."}, status=400)

        changes = []
        labels = {"label": "Shared name", "species_label": "Species label", "placement_note": "Placement"}
        for key, new_value in submitted.items():
            previous = getattr(plant, key)
            if new_value != previous:
                if key == "is_active":
                    changes.append(
                        "Plant restored to active care" if new_value else
                        "Plant archived; private history and photos retained, no care recorded"
                    )
                else:
                    changes.append(f"{labels[key]}: {previous or '(none)'} → {new_value or '(none)'}")

        if changes:
            if ("species_label" in submitted and submitted["species_label"] != plant.species_label
                    and plant.verified_species_id is not None):
                # A customer correction cannot keep showing guidance for a previous verified identity.
                serializer.save(verified_species=None, identity_reference="",
                                identity_verified_by=None, identity_verified_at=None)
                changes.append("Botanical verification cleared pending review")
            else:
                serializer.save()
            PlantEvent.objects.create(
                plant=plant,
                actor=request.user,
                kind=PlantEvent.Kind.OBSERVATION,
                evidence_type=PlantEvent.Evidence.OBSERVED,
                observed_at=timezone.now(),
                note="Authorized plant record update (not a biological diagnosis or a care action): " + "; ".join(changes),
            )

        return Response(PlantSerializer(
            plant, context={"request": request, "editable_space_ids": {plant.space_id}},
        ).data)


class PlantRelocationView(APIView):
    """Relocate a privately owned specimen without transferring access to its history."""
    permission_classes = [IsAuthenticated]

    @transaction.atomic
    def post(self, request, plant_id):
        target = parse_plantupia_uuid(request.data.get("space"))
        if target is None:
            return Response({"space": ["Choose a destination space."]}, status=400)
        plant = get_object_or_404(
            PlantUnit.objects.select_for_update(of=("self",)), pk=plant_id, space__owner=request.user,
        )
        if not plant.is_active or hasattr(plant, "installation_manifest_row"):
            return Response({"detail": "Only active personal plants can be moved."}, status=409)
        allowed = Space.objects.filter(
            owner=request.user, pk__in={plant.space_id, target},
        )
        locked = {
            space.pk: space for space in Space.objects.select_for_update().filter(pk__in=allowed.values("pk")).order_by("pk")
        }
        if (plant.space_id not in locked or target not in locked
                or SpaceMember.objects.filter(space_id__in=locked).exists()):
            return Response({"detail": "Choose one of your own unshared spaces."}, status=404)
        if plant.space_id != target:
            previous = locked[plant.space_id]
            plant.space_id = target
            plant.placement_note = ""
            plant.save(update_fields=("space", "placement_note"))
            PlantEvent.objects.create(
                plant=plant, actor=request.user, kind=PlantEvent.Kind.OBSERVATION,
                evidence_type=PlantEvent.Evidence.REPORTED, observed_at=timezone.now(),
                note=f"Moved from {previous.name} to {locked[target].name}.",
            )
        return Response(PlantSerializer(
            plant, context={"request": request, "editable_space_ids": {plant.space_id}},
        ).data)


def parse_plantupia_uuid(value):
    try:
        return UUID(value) if isinstance(value, str) else None
    except ValueError:
        return None


class PlantCoverPhotoView(APIView):
    """The customer's first REAL specimen photo after receiving their plant.

    Care-authorized members may photograph a shared PlantUnit. This does not
    change the company's botanical verification, inventory, customer order, or
    create a public social post. Viewers and strangers cannot write any photo.
    """
    permission_classes = [IsAuthenticated]
    parser_classes = [MultiPartParser, FormParser]

    @transaction.atomic
    def post(self, request, plant_id):
        plant = get_object_or_404(
            accessible_plants(request.user).select_for_update(), pk=plant_id,
        )
        if not plant.is_active:
            return Response(
                {"detail": "Restore this plant before changing its photograph."},
                status=409,
            )
        if not can_record(request.user, plant):
            return Response({"detail": "Read-only plant membership."}, status=403)
        serializer = PlantCoverPhotoUploadSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)

        plant.cover_photo = serializer.validated_data["cover_photo"]
        plant.save(update_fields=["cover_photo"])
        # This is a real user upload, but not a watered/treated/healthy event.
        # The actual photograph is the private PlantUnit cover; timeline event
        # is an auditable description, not a second potentially stale photo.
        PlantEvent.objects.create(
            plant=plant, actor=request.user,
            kind=PlantEvent.Kind.OBSERVATION,
            evidence_type=PlantEvent.Evidence.OBSERVED,
            observed_at=timezone.now(),
            note="A care-authorized person updated this plant's private portrait. "
                 "No plant treatment, health condition or species verification is implied.",
        )
        return Response(
            PlantSerializer(
                plant,
                context={
                    "request": request,
                    "editable_space_ids": {plant.space_id},
                },
            ).data,
        )


class PlantEventsView(APIView):
    permission_classes = [IsAuthenticated]

    def get_plant(self, request, plant_id):
        return get_object_or_404(accessible_plants(request.user), pk=plant_id)

    def get(self, request, plant_id):
        plant = self.get_plant(request, plant_id)
        with timezone.override(calendar_zone(request.query_params.get("calendar_zone"))):
            return self.history(request, plant)

    def history(self, request, plant):
        raw_offset = request.query_params.get("offset", "0")
        try:
            offset = int(raw_offset)
            if offset < 0 or offset > 1000000:
                raise ValueError
        except (TypeError, ValueError):
            return Response({"detail": "Invalid event history offset."}, status=400)
        # Years of observed history must not silently end after 100 entries.
        size = 20
        events_qs = plant.events.all()
        prior_for = request.query_params.get("previous_photo_for")
        if prior_for is not None:
            try:
                reference_id = UUID(prior_for)
            except ValueError:
                return Response({"detail": "Invalid photo record."}, status=400)
            reference = get_object_or_404(plant.events, pk=reference_id)
            if not reference.photo:
                events_qs = events_qs.none()
            else:
                events_qs = events_qs.filter(
                    observed_at__date__lt=timezone.localdate(reference.observed_at),
                    photo__isnull=False,
                ).exclude(photo="").exclude(photo=reference.photo.name)
            size = 1
        if "observed_on" in request.query_params:
            try:
                day = date.fromisoformat(request.query_params["observed_on"])
            except ValueError:
                return Response({"detail": "Invalid observation date."}, status=400)
            events_qs = events_qs.filter(observed_at__date=day)
        if request.query_params.get("pending_followups") == "1":
            events_qs = events_qs.filter(
                follow_up_on__isnull=False, follow_up_completed_at__isnull=True,
            ).order_by("follow_up_on", "created_at") if plant.is_active else events_qs.none()
        else:
            events_qs = events_qs.order_by("-observed_at", "-created_at", "-pk")
        rows = list(events_qs[offset:offset + size + 1])
        return Response({
            "results": PlantEventSerializer(rows[:size], many=True, context={"request": request}).data,
            "next_offset": offset + size if len(rows) > size else None,
            "observed_on": request.query_params.get("observed_on"),
            "previous_photo_for": prior_for,
        })

    require_submission_identity = False

    def post(self, request, plant_id):
        plant = self.get_plant(request, plant_id)
        if not request.data.get("client_submission_id") and not plant.is_active:
            return Response({"detail": "Restore this archived plant before recording a new event."}, status=409)
        if not can_record(request.user, plant):
            return Response({"detail": "Read-only space membership."}, status=403)
        def create(receipt):
            if not plant.is_active:
                return Response({"detail": "Restore this archived plant before recording a new event."}, status=409)
            with transaction.atomic():
                s = PlantEventSerializer(
                    data=request.data, context={"request": request, "plant": plant},
                )
                s.is_valid(raise_exception=True)
                follow_up_for = s.validated_data.get("follow_up_for")
                if follow_up_for is not None:
                    # Reject duplicate closure even if two devices submit simultaneously.
                    updated = PlantEvent.objects.filter(
                        pk=follow_up_for.pk, plant=plant, follow_up_on__isnull=False,
                        follow_up_completed_at__isnull=True,
                    ).update(follow_up_completed_at=timezone.now())
                    if updated != 1:
                        return Response({"detail": "This check-in was already completed."}, status=409)
                photo = s.validated_data.get("photo")
                quality = capture_quality(photo)
                saved_photo = save_submission_photo(receipt, PlantEvent._meta.get_field("photo").storage, photo, "plantupia/events") if receipt and photo else photo
                event = s.save(plant=plant, actor=request.user, capture_quality=quality, **({"photo": saved_photo} if photo else {}))
            return Response(PlantEventSerializer(event, context={"request": request}).data, status=status.HTTP_201_CREATED)
        return submit(request, plant, "event", create, required=self.require_submission_identity)


class PlantEventSubmissionsView(PlantEventsView):
    require_submission_identity = True



class PlantFollowUpDateView(APIView):
    """Move a pending human-selected review without claiming the plant was checked."""
    permission_classes = [IsAuthenticated]

    @transaction.atomic
    def patch(self, request, plant_id, event_id):
        plant = get_object_or_404(accessible_plants(request.user), pk=plant_id)
        if not plant.is_active:
            return Response({"detail": "Archived plants have no active check-in schedule."}, status=409)
        if not can_record(request.user, plant):
            return Response({"detail": "Read-only space membership."}, status=403)

        event = get_object_or_404(
            PlantEvent.objects.select_for_update(),
            pk=event_id, plant=plant,
        )
        if event.follow_up_on is None or event.follow_up_completed_at is not None:
            return Response({"detail": "This review is no longer pending."}, status=409)

        requested = request.data.get("follow_up_on")
        if not isinstance(requested, str):
            return Response({"follow_up_on": "Choose a future check-in date."}, status=400)
        try:
            target = date.fromisoformat(requested)
        except ValueError:
            return Response({"follow_up_on": "Use a valid YYYY-MM-DD date."}, status=400)
        if target <= timezone.localdate():
            return Response({"follow_up_on": "Choose a date after today."}, status=400)
        if event.follow_up_on == target:
            return Response({"follow_up_on": "Choose a different date."}, status=400)

        previous = event.follow_up_on
        event.follow_up_on = target
        event.save(update_fields=("follow_up_on",))
        PlantEvent.objects.create(
            plant=plant,
            actor=request.user,
            kind=PlantEvent.Kind.OBSERVATION,
            evidence_type=PlantEvent.Evidence.OBSERVED,
            note=f"Check-in date changed by a person from {previous} to {target}. "
                 "This is a scheduling change, not observed plant care or a watering instruction.",
            observed_at=timezone.now(),
        )
        return Response({
            "id": str(event.pk),
            "follow_up_on": target.isoformat(),
            "pending": True,
        })


class PlantNicknameView(APIView):
    permission_classes = [IsAuthenticated]

    def put(self, request, plant_id):
        plant = get_object_or_404(accessible_plants(request.user), pk=plant_id)
        name = request.data.get("nickname")
        if not isinstance(name, str) or not name.strip() or len(name.strip()) > 80:
            return Response({"nickname": "Provide a name of 1–80 characters."}, status=400)
        PlantNickname.objects.update_or_create(
            plant=plant, user=request.user, defaults={"nickname": name.strip()}
        )
        return Response({"id": str(plant.pk), "my_name": name.strip()})


# The questions API deliberately reuses Nova Post/Comment media and moderation.
# Sharing a public photo is an EXPLICIT user action. No private plant data is
# serialized in Circle; public_topic is authored by the user, not inferred.
class PlantQuestionsView(APIView):
    permission_classes = [IsAuthenticated]

    def get(self, request, plant_id):
        from accounts.posts.views import public_post_queryset
        from accounts.serializers import PostSerializer

        plant = get_object_or_404(accessible_plants(request.user), pk=plant_id)
        allowed_post_ids = public_post_queryset(request).values("pk")
        links = PlantDiscussion.objects.filter(plant=plant).filter(
            Q(post__author=request.user) | Q(post_id__in=allowed_post_ids)
        ).select_related("post", "post__author")[:50]
        return Response({"results": [
            {
                "id": str(link.pk),
                "topic": link.public_topic,
                "resolved": bool(link.resolved_at),
                "post": PostSerializer(link.post, context={"request": request}).data,
            }
            for link in links
        ]})

    require_submission_identity = False

    def post(self, request, plant_id):
        from accounts.serializers import PostSerializer
        plant = get_object_or_404(accessible_plants(request.user), pk=plant_id)
        if not request.data.get("client_submission_id") and not plant.is_active:
            return Response({"detail": "Restore this archived plant before asking a new question."}, status=409)
        if not can_record(request.user, plant):
            return Response({"detail": "Read-only space membership."}, status=403)
        if request.data.get("public_share_consent") not in ("true", "True", True):
            return Response({"detail": "Confirm public photo sharing before posting."}, status=400)
        def create(receipt):
            if not plant.is_active:
                return Response({"detail": "Restore this archived plant before asking a new question."}, status=409)
            topic = str(request.data.get("public_topic", "")).strip()
            if not 1 <= len(topic) <= 80:
                return Response({"public_topic": "Choose a public topic of 1–80 characters."}, status=400)
            caption = str(request.data.get("caption", "")).strip()
            if not 1 <= len(caption) <= 500:
                return Response({"caption": "Write a question of 1–500 characters."}, status=400)
            # Public Nova posts must not preserve the original photo's GPS/EXIF,
            # even when the user consents to publishing the visible image.
            try:
                clean_photo = sanitize_public_plant_photo(request.FILES.get("image"))
            except ValueError as error:
                return Response({"image": str(error)}, status=400)
            if clean_photo is None:
                return Response({"image": "Select a photo to share publicly."}, status=400)
            data = {
                "caption": caption,
                "media_type": "image",
                "image": clean_photo,
            }
            serializer = PostSerializer(data=data, context={"request": request})
            serializer.is_valid(raise_exception=True)
            stored_photo = save_submission_photo(receipt, serializer.Meta.model._meta.get_field("image").storage, clean_photo, "posts/plantupia") if receipt else clean_photo
            post = serializer.save(author=request.user, image=stored_photo)
            link = PlantDiscussion.objects.create(plant=plant, post=post, public_topic=topic)
            return Response({
                "id": str(link.pk),
                "post_id": post.pk,
                "topic": topic,
                "resolved": False,
            }, status=201)
        return submit(request, plant, "question", create, required=self.require_submission_identity)


class PlantQuestionSubmissionsView(PlantQuestionsView):
    require_submission_identity = True


class PlantQuestionResolveView(APIView):
    permission_classes = [IsAuthenticated]

    @transaction.atomic
    def post(self, request, plant_id, discussion_id):
        plant = get_object_or_404(accessible_plants(request.user), pk=plant_id)
        if not plant.is_active:
            return Response({"detail": "Restore this archived plant before recording an outcome."}, status=409)
        link = get_object_or_404(
            PlantDiscussion.objects.select_for_update().select_related("post"),
            pk=discussion_id, plant=plant,
        )
        if link.post.author_id != request.user.pk or not can_record(request.user, plant):
            return Response({"detail": "Only the question author with care access may record its outcome."}, status=403)
        if link.resolved_at is not None:
            return Response({"detail": "This question already has a recorded outcome."}, status=409)
        note = request.data.get("note")
        if not isinstance(note, str) or not 1 <= len(note.strip()) <= 1500:
            return Response({"note": "Describe the observed outcome (1–1500 characters)."}, status=400)
        event = PlantEvent.objects.create(
            plant=plant, actor=request.user, kind=PlantEvent.Kind.OUTCOME,
            evidence_type=PlantEvent.Evidence.OBSERVED, note=note.strip(),
            observed_at=timezone.now(),
        )
        link.resolution_event = event
        link.resolved_at = timezone.now()
        link.save(update_fields=("resolved_at", "resolution_event"))
        return Response({"id": str(link.pk), "resolved": True, "event_id": str(event.pk)})


class PlantCircleView(APIView):
    permission_classes = [IsAuthenticated]

    def get(self, request):
        from accounts.posts.views import public_post_queryset
        from accounts.serializers import PostSerializer

        visible = public_post_queryset(request).filter(plantupia_discussion__isnull=False)
        if request.query_params.get("open") == "1":
            visible = visible.filter(plantupia_discussion__resolved_at__isnull=True)
        raw_cursor = request.query_params.get("cursor", "").strip()
        if raw_cursor:
            try:
                cursor = int(raw_cursor)
                if cursor <= 0:
                    raise ValueError
            except ValueError:
                return Response({"detail": "Invalid cursor."}, status=400)
            visible = visible.filter(id__lt=cursor)
        rows = list(visible.select_related("plantupia_discussion").order_by("-id")[:21])
        page, has_more = rows[:20], len(rows) > 20
        return Response({
            "results": [
                {
                    "id": str(post.plantupia_discussion.pk),
                    "topic": post.plantupia_discussion.public_topic,
                    "resolved": bool(post.plantupia_discussion.resolved_at),
                    "post": PostSerializer(post, context={"request": request}).data,
                }
                for post in page
            ],
            "next_cursor": str(page[-1].id) if has_more and page else None,
        })


class HandoverPreviewView(APIView):
    """QA-only authenticated minimal inventory summary; no private list."""
    permission_classes = [IsAuthenticated]

    def post(self, request):
        try:
            summary = preview_handover(
                token=request.data.get("invitation"), user=request.user,
            )
        except HandoverError as exc:
            return Response({"code": exc.code}, status=exc.http_status)
        return Response(summary, headers={"Cache-Control": "private, no-store"})


class HandoverClaimView(APIView):
    """QA-only atomic explicit acceptance; a QR scan alone does nothing."""
    permission_classes = [IsAuthenticated]

    def post(self, request):
        if request.data.get("confirm") is not True:
            return Response({"code": "confirmation_required"}, status=400)
        try:
            result = claim_handover(
                token=request.data.get("invitation"), user=request.user,
            )
        except HandoverError as exc:
            return Response({"code": exc.code}, status=exc.http_status)
        return Response(result, headers={"Cache-Control": "private, no-store"})
