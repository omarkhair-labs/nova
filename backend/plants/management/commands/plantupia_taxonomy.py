import json
from pathlib import Path
from zipfile import BadZipFile

from django.core.management.base import BaseCommand, CommandError

from plants.botanical.classification import import_family_classification
from plants.botanical.models import BotanicalRelease
from plants.botanical.taxonomy import (
    ATTRIBUTION, WCVP_LICENSE, WCVP_V16_SHA256, WCVP_V16_URL,
    activate_release, dry_run, import_archive, sha256_file,
)


class Command(BaseCommand):
    help = "Validate or import a pinned WCVP archive, inspect it, or switch the active taxonomy release."

    def add_arguments(self, parser):
        parser.add_argument("action", choices=["dry-run", "import", "status", "activate", "rollback", "classify"])
        parser.add_argument("--archive", type=Path)
        parser.add_argument("--release", default="wcvp-16")
        parser.add_argument("--sha256", default=WCVP_V16_SHA256)
        parser.add_argument("--source-url", default=WCVP_V16_URL)
        parser.add_argument("--batch-size", default=20000, type=int)
        parser.add_argument("--batch-limit", type=int)
        parser.add_argument("--apply", action="store_true")

    def handle(self, *args, **options):
        action, version = options["action"], options["release"]
        try:
            if action in {"activate", "rollback"}:
                release = activate_release(version)
                report = {"active": release.version, **release.report}
            elif action == "status":
                report = list(BotanicalRelease.objects.order_by("-created_at").values(
                    "version", "source_url", "archive_sha256", "license_url", "name_checkpoint",
                    "distribution_checkpoint", "prepared", "active", "report",
                ))
            elif action == "classify":
                if options["archive"] is None:
                    raise CommandError("--archive must refer to the World Flora Online 2026-06 data package.")
                release = BotanicalRelease.objects.get(version=version, prepared=True)
                report = import_family_classification(options["archive"], release, options["apply"])
            else:
                report = self.ingest(action, version, options)
        except (OSError, ValueError, KeyError, BadZipFile, BotanicalRelease.DoesNotExist) as error:
            raise CommandError(str(error)) from error
        self.stdout.write(json.dumps(report, ensure_ascii=False))

    def ingest(self, action, version, options):
        path, expected_hash = options["archive"], options["sha256"]
        if path is None:
            raise CommandError("--archive is required")
        if not 1 <= options["batch_size"] <= 50000 or (
            options["batch_limit"] is not None and options["batch_limit"] < 1
        ):
            raise CommandError("Choose a positive batch size up to 50,000 and a positive batch limit.")
        if not options["source_url"].startswith("https://"):
            raise CommandError("Use a pinned HTTPS Kew archive URL.")
        actual_hash = sha256_file(path)
        if expected_hash != actual_hash:
            raise CommandError(f"Archive SHA-256 mismatch. Found {actual_hash}.")
        if action == "dry-run":
            return {"version": version, "sha256": actual_hash, **dry_run(path)}

        release, _ = BotanicalRelease.objects.get_or_create(
            version=version,
            defaults={"archive_sha256": actual_hash, "source_url": options["source_url"],
                      "license_url": WCVP_LICENSE, "attribution": ATTRIBUTION},
        )
        if release.archive_sha256 != actual_hash or release.source_url != options["source_url"]:
            raise CommandError("A different archive or source is already recorded for this version.")
        return {"version": version, "sha256": actual_hash,
                **import_archive(path, release, options["batch_size"], options["batch_limit"])}
