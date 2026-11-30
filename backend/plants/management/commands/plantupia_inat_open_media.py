"""Stage or fetch licensed photos using versioned iNaturalist metadata."""
from contextlib import closing
from datetime import date
import json
from pathlib import Path
import sqlite3

from django.core.management.base import BaseCommand, CommandError

from plants.botanical.models import BotanicalIdentityMatch
from plants.botanical.open_media import acquire, open_stage, report, stage_file
from plants.botanical.resolution import active_release
from plants.management.commands.plantupia_botanical_enrich import provider_job_lock


class Command(BaseCommand):
    help = "Join official Open Data metadata and acquire photo batches through the existing botanical pipeline."

    def add_arguments(self, parser):
        parser.add_argument("action", choices=("stage", "acquire", "status"))
        parser.add_argument("--checkpoint", type=Path, required=True)
        parser.add_argument("--snapshot", type=date.fromisoformat, required=True)
        parser.add_argument("--manifest", type=Path, help="JSON paths, ETags and partial flags for each source.")
        parser.add_argument("--limit", type=int, default=100)
        parser.add_argument("--per-species", type=int, default=2)

    def handle(self, *args, **options):
        release = active_release()
        if release is None:
            raise CommandError("Activate a taxonomy release first.")
        if not 1 <= options["limit"] <= 1000 or not 1 <= options["per_species"] <= 5:
            raise CommandError("Use limit 1–1000 and per-species 1–5.")
        action, snapshot = options["action"], options["snapshot"].isoformat()
        try:
            with closing(open_stage(options["checkpoint"], release.version, snapshot)) as db:
                if action == "stage":
                    prepare(db, release, snapshot, options["manifest"])
                batch = None
                if action == "acquire":
                    if db.execute("SELECT count(*) FROM checkpoint WHERE done").fetchone()[0] != 3:
                        raise ValueError("Stage observations, photos and contributors before acquisition.")
                    with provider_job_lock():
                        batch = acquire(db, release, snapshot, options["limit"], options["per_species"])
                result = report(db)
                if batch is not None:
                    result["batch"] = batch
        except (ValueError, OSError, EOFError, KeyError, sqlite3.Error) as error:
            raise CommandError(str(error)) from error
        self.stdout.write(json.dumps(result, ensure_ascii=False))


def prepare(db, release, snapshot, manifest):
    if manifest is None:
        raise ValueError("--manifest is required for staging.")
    sources = json.loads(manifest.read_text())
    mapped = set(BotanicalIdentityMatch.objects.filter(release=release, provider="inat-open", state="confirmed",
                                                       evidence__snapshot=snapshot).values_list("external_id", flat=True))
    if not mapped:
        raise ValueError("Load the taxonomy crosswalk from this snapshot first.")
    for kind in ("observations", "photos", "observers"):
        entry = sources[kind]
        path, etag, partial = Path(entry["path"]), entry["etag"], entry["partial"]
        if path.name != f"{kind}.csv.gz" or not etag or not isinstance(partial, bool):
            raise ValueError(f"Invalid snapshot manifest for {kind}.")
        stage_file(db, kind, path, etag, partial, mapped)
