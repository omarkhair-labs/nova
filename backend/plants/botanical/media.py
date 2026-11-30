"""License and image validation for public botanical media."""
import hashlib
from dataclasses import dataclass
from html import unescape
from io import BytesIO
from urllib.parse import urlparse
from uuid import UUID

from botocore.exceptions import BotoCoreError, ClientError
from django.core.files.base import ContentFile
from django.core.files.storage import storages
from django.db import transaction
from django.utils.html import strip_tags
from PIL import Image, ImageOps, UnidentifiedImageError

from .enrichment import CC0, property_values
from .models import BotanicalMedia
from .providers import ProviderUnavailable
from .resolution import exact_name_targets, materialize_species
from .taxonomy import normalize_name

CC_BY = "https://creativecommons.org/licenses/by/4.0/"
SUPPORTED = {CC0, *(f"https://creativecommons.org/licenses/by/{version}/" for version in ("1.0", "2.0", "2.5", "3.0", "4.0"))}
WIDTHS = (160, 360, 960)


@dataclass(frozen=True)
class MediaCandidate:
    provider: str
    provider_id: str
    url: str
    source: str
    photographer: str
    license_url: str
    evidence: dict


def botanical_storage():
    return storages["botanical"]


def format_license(value):
    return value.replace("http://", "https://", 1).rstrip("/") + "/" if value else ""


def inaturalist_candidates(taxon, client):
    provider = "https://api.inaturalist.org/v1/"
    results = client.json(provider + "taxa", q=taxon.name, rank="species",
                          is_active="true", per_page=20).get("results", [])
    exact = [record for record in results if normalize_name(record.get("name", "")) == taxon.normalized
             and record.get("rank") == "species" and record.get("is_active", True)]
    if len(exact) != 1:
        return
    provider_taxon = exact[0]["id"]
    observations = client.json(provider + "observations", taxon_id=provider_taxon,
                               quality_grade="research", photo_license="cc0,cc-by",
                               photos="true", per_page=12, order_by="votes").get("results", [])
    for observation in observations:
        if (observation.get("taxon") or {}).get("id") != provider_taxon or observation.get("quality_grade") != "research":
            continue
        for photo in observation.get("photos", [])[:1]:
            license_url = {"cc0": CC0, "cc-by": CC_BY}.get(photo.get("license_code"), "")
            url = photo.get("url", "")
            if not photo.get("id") or not observation.get("id") or not url:
                continue
            # Medium variants may be too small for a full reference profile.
            original = url.replace("/square.", "/original.").replace("/small.", "/original.")
            yield MediaCandidate(
                "inaturalist", str(photo["id"]), original,
                f"https://www.inaturalist.org/observations/{observation['id']}",
                photo.get("attribution", ""), license_url, {
                    "taxon_id": provider_taxon, "name": exact[0]["name"],
                    "observation_id": observation["id"], "quality_grade": "research",
                },
            )


def commons_candidates(taxon, entity, client):
    if not entity:
        return
    titles = ["File:" + title for title in property_values(entity, "P18") if isinstance(title, str)][:3]
    if not titles:
        return
    result = client.json(
        "https://commons.wikimedia.org/w/api.php", action="query", titles="|".join(titles),
        prop="imageinfo", iiprop="url|size|extmetadata", formatversion=2, format="json",
    )
    for page in result.get("query", {}).get("pages", []):
        for image in page.get("imageinfo", [])[:1]:
            metadata = image.get("extmetadata", {})
            credit = unescape(strip_tags(metadata.get("Artist", {}).get("value", ""))).strip()
            license_url = format_license(metadata.get("LicenseUrl", {}).get("value", ""))
            if not image.get("url") or not image.get("descriptionurl") or not page.get("pageid"):
                continue
            yield MediaCandidate(
                "commons", str(page["pageid"]), image["url"], image["descriptionurl"],
                credit, license_url,
                {"wikidata": entity["id"], "wikidata_revision": entity["lastrevid"], "name": taxon.name,
                 "basis": "Exact Wikidata taxon name and associated Commons image (P18)"},
            )


def image_variants(raw):
    try:
        with Image.open(BytesIO(raw), formats=["JPEG", "PNG", "WEBP"]) as source:
            if min(source.size) < 540 or max(source.size) > 9000 or source.width * source.height > 32_000_000:
                raise ValueError("Photograph is outside the supported resolution.")
            original = ImageOps.exif_transpose(source).convert("RGB")
    except (UnidentifiedImageError, OSError, Image.DecompressionBombError) as error:
        raise ValueError("Unsupported or unreadable photograph.") from error
    tiny = original.convert("L").resize((9, 8))
    pixels = list(tiny.get_flattened_data() if hasattr(tiny, "get_flattened_data") else tiny.getdata())
    fingerprint = 0
    for y in range(8):
        for x in range(8):
            position = y * 9 + x
            fingerprint = (fingerprint << 1) | int(pixels[position] > pixels[position + 1])
    variants = {}
    for width in WIDTHS:
        variant = original.copy()
        max_height = round(width * 1.5)
        variant.thumbnail((width, max_height), Image.Resampling.LANCZOS)
        buffer = BytesIO()
        variant.save(buffer, format="WEBP", quality=82, method=5)
        variants[str(width)] = buffer.getvalue()
    return original.size, f"{fingerprint:016x}", variants


def qualify(taxon, media, client):
    existing = BotanicalMedia.objects.filter(provider=media.provider, provider_id=media.provider_id).first()
    if existing and (existing.source_id != taxon.source_id or existing.state in {"qualified", "approved", "withdrawn"}):
        return existing
    evidence = {
        "original_url": media.url, "source_url": media.source, "photographer": media.photographer[:300],
        "license_url": media.license_url, "evidence": media.evidence,
    }
    try:
        if media.license_url not in SUPPORTED or not media.photographer.strip():
            raise ValueError("Photo license or photographer attribution is unavailable or unsupported.")
        if [t.source_id for t in exact_name_targets(taxon.release, media.evidence["name"], taxon.family)] != [taxon.source_id]:
            raise ValueError("Source taxon did not resolve uniquely to the expected WCVP species.")
        raw = client.image(media.url)
        digest = hashlib.sha256(raw).hexdigest()
        if BotanicalMedia.objects.filter(sha256=digest).exclude(provider=media.provider, provider_id=media.provider_id).exists():
            raise ValueError("Exact image duplicate.")
        size, fingerprint, contents = image_variants(raw)
        other = BotanicalMedia.objects.filter(source_id=taxon.source_id, state__in=["qualified", "approved"])
        if any((int(value, 16) ^ int(fingerprint, 16)).bit_count() <= 5 for value in
               other.exclude(perceptual_hash="").values_list("perceptual_hash", flat=True)):
            raise ValueError("Perceptual duplicate within this species.")
        output = {}
        for width, data in contents.items():
            variant_digest = hashlib.sha256(data).hexdigest()
            key = f"v1/{digest}/{width}-{variant_digest[:16]}.webp"
            storage = botanical_storage()
            if not storage.exists(key):
                if storage.save(key, ContentFile(data)) != key:
                    raise ProviderUnavailable("Storage did not keep the content-addressed filename.")
            output[width] = {"key": key, "bytes": len(data)}
        evidence.update(state="qualified", reason="", sha256=digest, perceptual_hash=fingerprint,
                        width=size[0], height=size[1], variants=output)
    except ValueError as error:
        evidence.update(state="quarantine", reason=str(error)[:200])
    except (ProviderUnavailable, OSError, BotoCoreError, ClientError) as error:
        evidence.update(state="retry", reason=str(error)[:200])
    return BotanicalMedia.objects.update_or_create(
        provider=media.provider, provider_id=media.provider_id,
        defaults={"source_id": taxon.source_id, **evidence},
    )[0]


@transaction.atomic
def approve_image(pk, taxon):
    from plants.models import BotanicalSpecies

    species = materialize_species(taxon)
    BotanicalSpecies.objects.select_for_update().get(pk=species.pk)
    asset = BotanicalMedia.objects.select_for_update().get(id=pk, source_id=taxon.source_id)
    if (
        asset.state not in ("qualified", "approved") or asset.license_url not in SUPPORTED
        or not asset.photographer or set(asset.variants) != {str(width) for width in WIDTHS}
    ):
        raise ValueError("A reviewer can only approve a qualified image with all variants and provenance.")
    # A previously curated portrait stays authoritative.
    if not species.reference_photo:
        BotanicalMedia.objects.filter(source_id=taxon.source_id, primary=True).exclude(pk=pk).update(primary=False)
        asset.primary = True
    asset.state = "approved"
    asset.save(update_fields=["state", "primary", "updated_at"])
    return asset


def recheck_license(asset, client):
    if asset.provider == "commons":
        result = client.json("https://commons.wikimedia.org/w/api.php", action="query", pageids=asset.provider_id,
                             prop="imageinfo", iiprop="extmetadata", formatversion=2, format="json")
        pages = result.get("query", {}).get("pages", [])
        metadata = (pages[0].get("imageinfo") or [{}])[0].get("extmetadata", {}) if pages else {}
        return format_license(metadata.get("LicenseUrl", {}).get("value", "")) == asset.license_url
    if asset.provider == "inaturalist":
        obs_id = asset.evidence.get("observation_id")
        endpoint = "https://api.inaturalist.org/v1/observations"
        if isinstance(obs_id, int):
            result = client.json(f"{endpoint}/{obs_id}").get("results", [])
        else:
            try:
                observation_uuid = str(UUID(asset.evidence.get("observation_uuid", "")))
            except (ValueError, TypeError, AttributeError):
                return False
            result = client.json(endpoint, uuid=observation_uuid, per_page=1).get("results", [])
            result = [obs for obs in result if obs.get("uuid") == observation_uuid
                      and (obs.get("taxon") or {}).get("id") == asset.evidence.get("taxon_id")
                      and obs.get("quality_grade") == "research"]
        for obs in result:
            for photo in obs.get("photos", []):
                if str(photo.get("id")) == asset.provider_id:
                    return {"cc0": CC0, "cc-by": CC_BY}.get(photo.get("license_code")) == asset.license_url
    return False
