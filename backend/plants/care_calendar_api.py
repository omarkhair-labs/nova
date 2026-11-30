"""One authenticated calendar projection over private records and pending care.

This is read-only. It never invents tasks, infers watering, grants access to
another person's plant, or copies care events to a second datastore.
"""
from datetime import date, timedelta

from django.db.models import Count
from django.db.models.functions import TruncDate
from rest_framework.permissions import IsAuthenticated
from rest_framework.response import Response
from rest_framework.views import APIView

from .calendar_time import calendar_zone
from .models import PlantEvent, PlantNickname
from .views import accessible_plants


class PlantCareCalendarHistoryView(APIView):
    permission_classes = [IsAuthenticated]

    def get(self, request):
        start_text = request.query_params.get("from", "")
        end_text = request.query_params.get("to", "")
        try:
            start = date.fromisoformat(start_text)
            end = date.fromisoformat(end_text)
            if not (start <= end <= start + timedelta(days=41)):
                raise ValueError
        except (ValueError, TypeError, OverflowError):
            return Response({"detail": "Select a valid inclusive date range of at most 42 days."}, status=400)

        # Public post activity never leaks private plant history. Membership
        # and ownership are checked using the same My Plants ACL.
        visible = accessible_plants(request.user).values("pk")
        zone = calendar_zone(request.query_params.get("calendar_zone"))
        rows = list(
            PlantEvent.objects.filter(plant_id__in=visible)
            .annotate(day=TruncDate("observed_at", tzinfo=zone)).filter(day__range=(start, end))
            .values("day", "plant_id", "plant__label", "kind")
            .annotate(count=Count("id"))
            .order_by("day", "plant_id", "kind")
        )
        planned_limit = 500
        planned = list(
            PlantEvent.objects.filter(
                plant_id__in=visible, plant__is_active=True,
                follow_up_on__range=(start, end), follow_up_completed_at__isnull=True,
            )
            .values("id", "follow_up_on", "plant_id", "plant__label", "kind", "note")
            .order_by("follow_up_on", "plant_id", "id")[:planned_limit + 1]
        )
        plant_ids = {row["plant_id"] for row in rows + planned}
        nicknames = dict(
            PlantNickname.objects.filter(user=request.user, plant_id__in=plant_ids)
            .values_list("plant_id", "nickname")
        )
        result = [
            {
                "date": row["day"].isoformat(),
                "plant_id": str(row["plant_id"]),
                "plant_name": nicknames.get(row["plant_id"]) or row["plant__label"],
                "kind": row["kind"],
                "count": row["count"],
                "state": "recorded",
            }
            for row in rows
        ]
        pending = [
            {
                "id": str(row["id"]),
                "date": row["follow_up_on"].isoformat(),
                "plant_id": str(row["plant_id"]),
                "plant_name": nicknames.get(row["plant_id"]) or row["plant__label"],
                "kind": row["kind"],
                "title": row["note"] if row["kind"] == PlantEvent.Kind.TASK else "",
            }
            for row in planned[:planned_limit]
        ]
        return Response(
            {"results": result, "planned": pending, "planned_truncated": len(planned) > planned_limit},
            headers={"Cache-Control": "private, no-store", "Vary": "Authorization, Cookie"},
        )
