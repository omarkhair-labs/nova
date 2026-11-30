import gzip
from pathlib import Path
from tempfile import TemporaryDirectory

from django.test import SimpleTestCase

from .botanical.media import CC_BY, recheck_license
from .botanical.models import BotanicalMedia
from .botanical.open_media import open_data_download_size, open_stage, ranked_candidates, report, stage_file


class OpenMediaTests(SimpleTestCase):
    def test_extended_observation_prefix_rejoins_prior_photo_rows(self):
        with TemporaryDirectory() as directory:
            base = Path(directory)
            db = open_stage(base / "checkpoint.sqlite3", "wcvp-16", "2026-11-27")
            self.addCleanup(db.close)
            observed, photos = (base / name for name in ("observations.csv.gz", "photos.csv.gz"))
            obs_header = b"observation_uuid\ttaxon_id\tquality_grade\tobserved_on\n"
            photo_header = b"photo_id\tobservation_uuid\tobserver_id\textension\tlicense\tposition\twidth\theight\n"
            first = gzip.compress(obs_header + b"first\t41\tresearch\t2022-10-19\n")
            last = gzip.compress(b"second\t42\tresearch\t2022-10-20\nother\t42\tcasual\t2022-10-20\n")
            observed.write_bytes(first)
            photos.write_bytes(gzip.compress(photo_header + b"10\tfirst\t31\tjpg\tCC-BY\t0\t600\t650\n"
                                             b"11\tsecond\t31\tjpg\tCC0\t0\t600\t650\n"
                                             b"12\tfirst\t31\tjpg\tCC-BY-NC\t0\t600\t650\n"
                                             b"13\tother\t31\tjpg\tCC0\t0\t600\t650\n"))
            stage_file(db, "observations", observed, "pinned", True, {"41", "42"})
            stage_file(db, "photos", photos, "pinned", False, set())
            self.assertEqual(report(db)["eligible_media"], 1)
            observed.write_bytes(first + last)
            stage_file(db, "observations", observed, "pinned", False, {"41", "42"})
            stage_file(db, "photos", photos, "pinned", False, set())
            self.assertEqual(report(db)["eligible_media"], 2)
            self.assertEqual(report(db)["checkpoints"]["observations"]["rows"], 3)
            observed.write_bytes(b"X" + (first + last)[1:])
            with self.assertRaisesMessage(ValueError, "checkpointed byte prefix changed"):
                stage_file(db, "observations", observed, "pinned", False, {"41", "42"})

    def test_terminal_candidate_does_not_consume_the_species_photo_quota(self):
        with TemporaryDirectory() as directory:
            db = open_stage(Path(directory) / "checkpoint.sqlite3", "wcvp-16", "2026-11-27")
            self.addCleanup(db.close)
            db.execute("CREATE TEMP TABLE priority (taxon INTEGER PRIMARY KEY)")
            db.execute("INSERT INTO contributor VALUES (5, 'Fixture photographer')")
            db.executemany("INSERT INTO candidate VALUES (?, ?, 5, 'jpg', 'cc0', ?, 700, 700, 4, 2026)", [
                (11, "observation-one", 0), (12, "observation-two", 1), (13, "observation-three", 2),
            ])
            db.execute("INSERT INTO result VALUES (11, 'quarantine', 1, 'Duplicate image')")
            self.assertEqual([row[0] for row in ranked_candidates(db, 10, 1)], [12])
            db.execute("INSERT INTO result VALUES (12, 'qualified', 2, '')")
            self.assertEqual(ranked_candidates(db, 10, 1), [])
            self.assertEqual([row[0] for row in ranked_candidates(db, 10, 2)], [13])

    def test_provider_size_keeps_enough_pixels_for_plantupia_photo(self):
        self.assertEqual(open_data_download_size(2000, 1500), "large")
        self.assertEqual(open_data_download_size(1500, 2000), "large")
        self.assertEqual(open_data_download_size(2048, 950), "original")
        self.assertEqual(open_data_download_size(820, 800), "original")

    def test_bulk_license_audit_checks_uuid_taxon_and_photo(self):
        observation = "0c1c48c9-3cea-4381-bf76-c7647ab0f520"
        asset = BotanicalMedia(provider="inaturalist", provider_id="123", license_url=CC_BY,
                               evidence={"observation_uuid": observation, "taxon_id": 456})

        class Stub:
            def json(self, url, **kwargs):
                if not url.endswith("/observations") or kwargs["uuid"] != observation:
                    raise AssertionError("Incorrect Open Data observation lookup")
                return {"results": [{"uuid": observation, "taxon": {"id": 456}, "quality_grade": "research",
                                     "photos": [{"id": 123, "license_code": "cc-by"}]}]}

        self.assertTrue(recheck_license(asset, Stub()))
        asset.evidence["taxon_id"] = 789
        self.assertFalse(recheck_license(asset, Stub()))
