from django.db import models
from django.db.models import Q


class BotanicalRelease(models.Model):
    version = models.CharField(max_length=40, unique=True)
    source_url = models.URLField(max_length=600)
    archive_sha256 = models.CharField(max_length=64, unique=True)
    attribution = models.CharField(max_length=240)
    license_url = models.URLField()
    name_checkpoint = models.PositiveIntegerField(default=0)
    distribution_checkpoint = models.PositiveIntegerField(default=0)
    prepared = models.BooleanField(default=False)
    active = models.BooleanField(default=False)
    created_at = models.DateTimeField(auto_now_add=True)
    report = models.JSONField(default=dict, blank=True)

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["active"], condition=Q(active=True), name="botanic_one_active_release"),
            models.CheckConstraint(condition=Q(active=False) | Q(prepared=True), name="botanic_active_prepared"),
        ]

    def __str__(self):
        return self.version


class BotanicalTaxon(models.Model):
    release = models.ForeignKey(BotanicalRelease, on_delete=models.CASCADE)
    source_id = models.PositiveBigIntegerField()
    accepted_id = models.PositiveBigIntegerField(null=True)
    parent_id = models.PositiveBigIntegerField(null=True)
    ipni = models.CharField(max_length=80, blank=True)
    powo = models.CharField(max_length=100, blank=True)
    name = models.CharField(max_length=240)
    normalized = models.CharField(max_length=240, db_collation=None)
    authors = models.CharField(max_length=320, blank=True)
    rank = models.CharField(max_length=45)
    status = models.CharField(max_length=45)
    family = models.CharField(max_length=100, blank=True)
    genus = models.CharField(max_length=100, blank=True)
    range_text = models.TextField(blank=True)
    lifeform = models.TextField(blank=True)
    climate = models.TextField(blank=True)

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["release", "source_id"], name="botanic_release_source"),
        ]
        indexes = [
            models.Index(fields=["release", "normalized", "source_id"],
                         opclasses=["int8_ops", "varchar_pattern_ops", "int8_ops"], name="botanic_name_prefix"),
            models.Index(fields=["release", "accepted_id", "source_id"], name="botanic_accepted_target"),
            models.Index(fields=["release", "ipni"], name="botanic_ext_ipni"),
        ]

    def __str__(self):
        return self.name


class BotanicalDistribution(models.Model):
    release = models.ForeignKey(BotanicalRelease, on_delete=models.CASCADE)
    locality_id = models.PositiveBigIntegerField()
    source_id = models.PositiveBigIntegerField()
    area_code = models.CharField(max_length=12)
    area_name = models.CharField(max_length=120)
    introduced = models.BooleanField()
    extinct = models.BooleanField()
    doubtful = models.BooleanField()

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["release", "locality_id"], name="botanic_dist_release_id"),
        ]
        indexes = [
            models.Index(fields=["release", "source_id"], name="botanic_dist_taxon"),
            models.Index(fields=["release", "area_code", "source_id"], name="botanic_dist_area"),
        ]


class BotanicalIdentityMatch(models.Model):
    """Provider evidence for a WCVP identity. Multiple candidates remain reviewable."""
    release = models.ForeignKey(BotanicalRelease, on_delete=models.CASCADE)
    source_id = models.PositiveBigIntegerField()
    provider = models.CharField(max_length=24)
    external_id = models.CharField(max_length=100, blank=True)
    state = models.CharField(max_length=16, choices=[
        ("confirmed", "Confirmed"), ("quarantine", "Quarantine"), ("retry", "Retry"),
    ])
    evidence = models.JSONField(default=dict, blank=True)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["release", "source_id", "provider"], name="botanic_match_provider"),
        ]
        indexes = [models.Index(fields=["provider", "external_id"], name="botanic_provider_id")]


class BotanicalMedia(models.Model):
    """Public botanical references are independent of any personal plant photo."""
    source_id = models.PositiveBigIntegerField(db_index=True)
    provider = models.CharField(max_length=24)
    provider_id = models.CharField(max_length=120)
    original_url = models.URLField(max_length=700)
    source_url = models.URLField(max_length=700)
    photographer = models.CharField(max_length=300, blank=True)
    license_url = models.URLField(blank=True)
    state = models.CharField(max_length=16, choices=[
        ("qualified", "Qualified"), ("approved", "Approved"), ("quarantine", "Quarantine"),
        ("retry", "Retry"), ("withdrawn", "Withdrawn"),
    ])
    reason = models.CharField(max_length=200, blank=True)
    sha256 = models.CharField(max_length=64, blank=True, db_index=True)
    perceptual_hash = models.CharField(max_length=16, blank=True)
    width = models.PositiveIntegerField(default=0)
    height = models.PositiveIntegerField(default=0)
    variants = models.JSONField(default=dict, blank=True)
    evidence = models.JSONField(default=dict, blank=True)
    primary = models.BooleanField(default=False)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["provider", "provider_id"], name="botanic_media_provider_id"),
            models.UniqueConstraint(fields=["source_id"], condition=Q(primary=True), name="botanic_one_primary"),
            models.CheckConstraint(condition=Q(primary=False) | Q(state="approved"), name="botanic_primary_approved"),
        ]


class BotanicalFact(models.Model):
    """An attributed observation or reference. Published care guides retain their own review."""
    source_id = models.PositiveBigIntegerField(db_index=True)
    field = models.CharField(max_length=36)
    language = models.CharField(max_length=12, blank=True)
    value = models.TextField()
    normalized = models.CharField(max_length=250, blank=True)
    source_url = models.URLField(max_length=700)
    license_url = models.URLField()
    attribution = models.CharField(max_length=200)
    source_version = models.CharField(max_length=80)
    state = models.CharField(max_length=16, choices=[
        ("sourced", "Sourced"), ("suggested", "Unreviewed suggestion"), ("withdrawn", "Withdrawn"),
    ], default="sourced")

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["source_id", "field", "language", "source_url", "value"],
                                    name="botanic_fact_provenance"),
        ]
        indexes = [
            models.Index(fields=["field", "normalized", "source_id"],
                         opclasses=["varchar_ops", "varchar_pattern_ops", "int8_ops"], name="botanic_fact_prefix"),
        ]


class BotanicalFamilyClassification(models.Model):
    """Supplementary higher ranks joined by an unambiguous WCVP family name."""
    release = models.ForeignKey(BotanicalRelease, on_delete=models.CASCADE)
    family = models.CharField(max_length=100)
    external_id = models.CharField(max_length=40)
    source_version = models.CharField(max_length=40)
    source_url = models.URLField()
    archive_sha256 = models.CharField(max_length=64)
    license_url = models.URLField()
    attribution = models.CharField(max_length=200)
    ranks = models.JSONField(default=dict)

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["release", "family"], name="botanic_family_release"),
        ]


class BotanicalProviderThrottle(models.Model):
    host = models.CharField(max_length=100, primary_key=True)
    retry_not_before = models.DateTimeField()
