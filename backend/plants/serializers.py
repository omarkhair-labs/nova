from rest_framework import serializers
from django.utils import timezone
from django.conf import settings
from .models import BotanicalSpecies, PlantEvent, PlantUnit, Space, SpaceMember


class SpaceSerializer(serializers.ModelSerializer):
    # Create permission is distinct from read access and from recording care.
    living_systems_enabled = serializers.SerializerMethodField()
    can_relocate_plants = serializers.SerializerMethodField()

    def get_can_relocate_plants(self, space):
        request = self.context.get("request")
        if request is None or space.owner_id != request.user.pk:
            return False
        shared_space_ids = self.context.get("shared_space_ids")
        if shared_space_ids is not None:
            return space.pk not in shared_space_ids
        return not space.memberships.exists()
    photo_identification_enabled = serializers.SerializerMethodField()

    def get_photo_identification_enabled(self, space):
        return bool(settings.PLANTUPIA_LIVING_SYSTEMS_ENABLED and settings.PLANTUPIA_SPECIES_MODEL_DIR)

    def get_living_systems_enabled(self, space):
        return settings.PLANTUPIA_LIVING_SYSTEMS_ENABLED

    can_add_plant = serializers.SerializerMethodField()

    class Meta:
        model = Space
        fields = ("id", "name", "description", "location_note", "environment", "can_add_plant", "can_relocate_plants", "living_systems_enabled", "photo_identification_enabled")

    def get_can_add_plant(self, space):
        request = self.context.get("request")
        if request is None or not request.user.is_authenticated:
            return False
        if space.owner_id == request.user.pk:
            return True
        manager_ids = self.context.get("manager_space_ids")
        if manager_ids is not None:
            return space.pk in manager_ids
        return SpaceMember.objects.filter(
            space=space, user=request.user, role=SpaceMember.Role.MANAGER,
        ).exists()


class SpaceUpdateSerializer(serializers.ModelSerializer):
    """Edit actual private space metadata; ownership and membership never come from the client."""

    class Meta:
        model = Space
        fields = ("name", "description", "location_note", "environment")
        extra_kwargs = {
            "name": {"required": False},
            "description": {"required": False},
            "location_note": {"required": False},
        }

    def validate_name(self, value):
        value = value.strip()
        if not value:
            raise serializers.ValidationError("Give your space a name.")
        return value


class PlantSerializer(serializers.ModelSerializer):
    my_name = serializers.SerializerMethodField()
    identity_state = serializers.SerializerMethodField()
    selected_species_key = serializers.CharField(source="selected_species.key", allow_null=True, read_only=True)
    can_record = serializers.SerializerMethodField()
    last_event_kind = serializers.CharField(read_only=True, allow_null=True)
    last_event_at = serializers.DateTimeField(read_only=True, allow_null=True)
    next_follow_up_on = serializers.DateField(read_only=True, allow_null=True)

    class Meta:
        model = PlantUnit
        fields = ("id", "space", "unit_type", "label", "cover_photo", "my_name", "species_label", "selected_species_key", "identity_state", "placement_note", "is_active", "can_record", "last_event_kind", "last_event_at", "next_follow_up_on")

    def get_identity_state(self, obj):
        if obj.verified_species_id:
            return "staff_verified"
        return "user_selected" if obj.selected_species_id else "unknown"

    def get_can_record(self, obj):
        return obj.is_active and obj.space_id in self.context.get("editable_space_ids", set())

    def get_my_name(self, obj):
        user = self.context["request"].user
        for item in obj.nicknames.all():
            if item.user_id == user.pk:
                return item.nickname
        return obj.label


class SpaceCreateSerializer(serializers.ModelSerializer):
    class Meta:
        model = Space
        fields = ("id", "name", "description", "location_note", "environment")
        read_only_fields = ("id",)

    def validate_name(self, value):
        value = value.strip()
        if not value:
            raise serializers.ValidationError("Give your space a name.")
        return value


class PlantCreateSerializer(serializers.ModelSerializer):
    selected_species_key = serializers.SlugField(required=False, allow_blank=True, max_length=100, write_only=True)
    # Take an ID rather than a Space object. The view strictly resolves it
    # against spaces the requester owns or manages.
    space = serializers.UUIDField()

    class Meta:
        model = PlantUnit
        fields = ("id", "space", "unit_type", "label", "species_label", "selected_species_key", "placement_note", "cover_photo")
        read_only_fields = ("id",)

    def validate_label(self, value):
        value = value.strip()
        if not value:
            raise serializers.ValidationError("Give your plant a name.")
        return value

    def validate_selected_species_key(self, key):
        if not key:
            return ""
        from .botanical.resolution import active_release, get_accepted, global_source_id
        from .species_library import visible_species
        if visible_species().filter(key=key).exists():
            return key
        source_id = global_source_id(key)
        taxon = get_accepted(active_release(), source_id) if source_id else None
        if taxon is None:
            raise serializers.ValidationError("Choose a species from the library or leave it unknown.")
        self.taxonomy_reference = taxon
        return key

    def create(self, validated_data):
        key = validated_data.pop("selected_species_key", "")
        if key:
            # Never grant verification based on client-submitted taxonomy.
            from .botanical.resolution import materialize_species
            taxon = getattr(self, "taxonomy_reference", None)
            existing = BotanicalSpecies.objects.filter(key=key).first()
            try:
                species = existing or (materialize_species(taxon) if taxon else BotanicalSpecies.objects.get(key=key))
            except ValueError as error:
                raise serializers.ValidationError({"selected_species_key": str(error)}) from error
            validated_data["selected_species"] = species
            validated_data["species_label"] = species.scientific_name
        return super().create(validated_data)

    def validate_cover_photo(self, photo):
        if not photo:
            return photo
        # Normalize uploaded cover images: strip GPS/EXIF metadata and
        # reject oversized/unsafe formats before putting bytes on storage.
        from .media import sanitize_public_plant_photo
        try:
            clean = sanitize_public_plant_photo(photo)
        except ValueError as error:
            raise serializers.ValidationError(str(error)) from error
        clean.name = "plant-cover.jpg"
        return clean


class PlantCoverPhotoUploadSerializer(serializers.Serializer):
    """A real, private specimen portrait uploaded after delivery or handover."""

    cover_photo = serializers.ImageField(required=True, allow_empty_file=False)

    def validate_cover_photo(self, photo):
        from .media import sanitize_public_plant_photo

        try:
            clean = sanitize_public_plant_photo(photo)
        except ValueError as error:
            raise serializers.ValidationError(str(error)) from error
        clean.name = "plant-cover.jpg"
        return clean


class PlantUpdateSerializer(serializers.ModelSerializer):
    """Human-corrected shared metadata and reversible archiving; no hard deletion."""

    class Meta:
        model = PlantUnit
        fields = ("label", "species_label", "placement_note", "is_active")
        extra_kwargs = {
            "label": {"required": False},
            "species_label": {"required": False},
            "placement_note": {"required": False},
        }

    def validate_label(self, value):
        value = value.strip()
        if not value:
            raise serializers.ValidationError("Give the shared plant a name.")
        return value


class PlantEventSerializer(serializers.ModelSerializer):
    class Meta:
        model = PlantEvent
        fields = (
            "id", "kind", "evidence_type", "note", "photo", "capture_quality", "observed_at", "created_at",
            "follow_up_on", "follow_up_completed_at", "follow_up_for",
        )
        read_only_fields = ("id", "created_at", "follow_up_completed_at", "capture_quality")

    def validate(self, attrs):
        follow_up_on = attrs.get("follow_up_on")
        if follow_up_on and follow_up_on < timezone.localdate():
            raise serializers.ValidationError({"follow_up_on": "Choose today or a future check-in date."})
        if attrs.get("kind") == PlantEvent.Kind.TASK:
            if not follow_up_on:
                raise serializers.ValidationError({"follow_up_on": "Choose a due date for this care task."})
            if not attrs.get("note", "").strip() or attrs.get("photo"):
                raise serializers.ValidationError({"note": "Give the care task a title."})
            attrs["evidence_type"] = PlantEvent.Evidence.REPORTED
        source = attrs.get("follow_up_for")
        if source is not None:
            plant = self.context.get("plant")
            if (
                plant is None or source.plant_id != plant.pk
                or source.follow_up_on is None or source.follow_up_completed_at is not None
                or attrs.get("kind") != PlantEvent.Kind.OUTCOME
            ):
                raise serializers.ValidationError({"follow_up_for": "Not an open follow-up for this plant."})
            if not attrs.get("note", "").strip():
                raise serializers.ValidationError({"note": "Describe what actually changed before closing a check-in."})
        if follow_up_on and attrs.get("kind") == PlantEvent.Kind.OUTCOME:
            raise serializers.ValidationError({"follow_up_on": "Create a new care/observation check-in instead."})
        return attrs
