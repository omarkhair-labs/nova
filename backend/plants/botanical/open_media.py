"""Checkpointed joins over official iNaturalist Open Data TSV snapshots."""
import gzip
import hashlib
from itertools import islice
import sqlite3

from plants.models import BotanicalSpecies

from .enrichment import CC0
from .media import CC_BY, MediaCandidate, qualify
from .models import BotanicalIdentityMatch, BotanicalTaxon
from .providers import ProviderClient

ORIGIN = "https://inaturalist-open-data.s3.amazonaws.com"
LICENSES = {"cc0": CC0, "cc-by": CC_BY}
FORMATS = {"jpg", "jpeg", "png", "webp"}
GROWER_PRIORITY = (
    "Adenium obesum", "Agave americana", "Anthurium andraeanum", "Begonia rex", "Ceratonia siliqua",
    "Cucumis sativus", "Cyperus papyrus", "Ficus lyrata", "Gardenia jasminoides", "Hibiscus rosa-sinensis",
    "Hoya carnosa", "Monstera adansonii", "Myrtus communis", "Nerium oleander", "Pelargonium graveolens",
    "Phoenix dactylifera", "Pistacia lentiscus", "Punica granatum", "Rosa chinensis", "Salvia officinalis",
    "Tecoma stans", "Thymus vulgaris", "Vachellia nilotica", "Vachellia tortilis",
)
COLUMNS = {
    "observations": {"observation_uuid", "taxon_id", "quality_grade", "observed_on"},
    "photos": {"observation_uuid", "photo_id", "observer_id", "extension", "license", "position", "width", "height"},
    "observers": {"observer_id", "login", "name"},
}
SCHEMA = """
CREATE TABLE IF NOT EXISTS config (release TEXT NOT NULL, snapshot TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS checkpoint (
    kind TEXT PRIMARY KEY, etag TEXT NOT NULL, bytes INTEGER NOT NULL, sha TEXT NOT NULL,
    rows INTEGER NOT NULL, complete INTEGER NOT NULL, done INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS observation (
    id TEXT PRIMARY KEY, taxon INTEGER NOT NULL, year INTEGER NOT NULL
) WITHOUT ROWID;
CREATE TABLE IF NOT EXISTS contributor (id INTEGER PRIMARY KEY, credit TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS candidate (
    id INTEGER PRIMARY KEY, observation TEXT NOT NULL, contributor INTEGER NOT NULL,
    extension TEXT NOT NULL, license TEXT NOT NULL, position INTEGER NOT NULL,
    width INTEGER NOT NULL, height INTEGER NOT NULL, taxon INTEGER NOT NULL, year INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS open_media_taxon ON candidate (taxon, id);
CREATE TABLE IF NOT EXISTS result (photo INTEGER PRIMARY KEY, state TEXT NOT NULL, asset INTEGER, reason TEXT NOT NULL);
"""


def open_stage(path, release, snapshot):
    db = sqlite3.connect(path)
    db.execute("PRAGMA journal_mode=WAL")
    db.executescript(SCHEMA)
    previous = db.execute("SELECT release, snapshot FROM config").fetchone()
    if previous and previous != (release, snapshot):
        db.close()
        raise ValueError("The checkpoint is for a different taxonomy release or provider snapshot.")
    if not previous:
        with db:
            db.execute("INSERT INTO config VALUES (?, ?)", (release, snapshot))
    return db


def fingerprint(path, prior_size):
    digest = hashlib.sha256()
    with path.open("rb") as source:
        remaining = prior_size
        while remaining:
            chunk = source.read(min(remaining, 256 * 1024))
            if not chunk:
                raise ValueError("Provider source is shorter than its checkpointed prefix.")
            digest.update(chunk)
            remaining -= len(chunk)
        old = digest.hexdigest()
        while chunk := source.read(256 * 1024):
            digest.update(chunk)
    return old, digest.hexdigest()


def source_rows(path, kind, skip, partial):
    with gzip.open(path, "rb") as source:
        columns = source.readline().decode("utf-8-sig").rstrip("\r\n").split("\t")
        if not COLUMNS[kind] <= set(columns):
            raise ValueError(f"Invalid metadata schema for {kind}.")
        try:
            for line in islice(iter(source.readline, b""), skip, None):
                if not line.endswith(b"\n"):
                    raise EOFError("Incomplete metadata row.")
                yield dict(zip(columns, line.decode("utf-8").rstrip("\r\n").split("\t")))
        except EOFError:
            if not partial:
                raise


def stage_file(db, kind, path, etag, partial, mapped):
    saved = db.execute("SELECT etag, bytes, sha, rows, done, complete FROM checkpoint WHERE kind=?", (kind,)).fetchone()
    size = path.stat().st_size
    old, digest = fingerprint(path, saved[1] if saved else 0)
    if saved and (etag != saved[0] or old != saved[2]):
        raise ValueError(f"The {kind} snapshot or its checkpointed byte prefix changed.")
    if saved and saved[1] == size and saved[4] and bool(saved[5]) == (not partial):
        return
    rows_done = saved[3] if saved else 0
    if kind == "observations" and rows_done:
        # A newer observation prefix can match photos previously scanned.
        with db:
            db.execute("UPDATE checkpoint SET rows=0, done=0 WHERE kind='photos'")
    rows = source_rows(path, kind, rows_done, partial)
    while batch := list(islice(rows, 32_000)):
        with db:
            insert_rows(db, kind, batch, mapped)
            rows_done += len(batch)
            db.execute("REPLACE INTO checkpoint VALUES (?, ?, ?, ?, ?, 0, 0)", (kind, etag, size, digest, rows_done))
    with db:
        db.execute("REPLACE INTO checkpoint VALUES (?, ?, ?, ?, ?, ?, 1)",
                   (kind, etag, size, digest, rows_done, not partial))


def insert_rows(db, kind, rows, mapped):
    if kind == "observations":
        db.executemany("INSERT OR IGNORE INTO observation VALUES (?, ?, ?)", (
            (r["observation_uuid"], int(r["taxon_id"]), int(r["observed_on"][:4] or 0))
            for r in rows if r["taxon_id"] in mapped and r["quality_grade"] == "research"
        ))
    elif kind == "observers":
        db.executemany("INSERT OR IGNORE INTO contributor VALUES (?, ?)", (
            (int(r["observer_id"]), (r["name"].strip() or r["login"].strip())[:300])
            for r in rows if r["observer_id"].isdigit() and (r["name"].strip() or r["login"].strip())
        ))
    else:
        db.execute("""CREATE TEMP TABLE IF NOT EXISTS photos (
            id INTEGER, observation TEXT, contributor INTEGER, extension TEXT,
            license TEXT, position INTEGER, width INTEGER, height INTEGER
        )""")
        db.execute("DELETE FROM photos")
        db.executemany("INSERT INTO photos VALUES (?, ?, ?, ?, ?, ?, ?, ?)", eligible_photos(rows))
        db.execute("""INSERT OR IGNORE INTO candidate
            SELECT p.*, o.taxon, o.year FROM photos p JOIN observation o ON o.id=p.observation""")


def eligible_photos(rows):
    for row in rows:
        ext, license_code = row["extension"].lower(), row["license"].lower()
        values = [row[key] for key in ("photo_id", "observer_id", "position", "width", "height")]
        if ext not in FORMATS or license_code not in LICENSES or any(not item.isdecimal() for item in values):
            continue
        photo, observer, position, width, height = map(int, values)
        if min(width, height) >= 540:
            yield photo, row["observation_uuid"], observer, ext, license_code, position, width, height


def acquire(db, release, snapshot, limit, per_taxon):
    preferred = set(BotanicalSpecies.objects.filter(wcvp_id__isnull=False, taxonomy_reference__has_key="identifier")
                    .values_list("wcvp_id", flat=True))
    preferred.update(BotanicalTaxon.objects.filter(release=release, name__in=GROWER_PRIORITY,
                                                  rank="Species", status="Accepted").values_list("source_id", flat=True))
    mapping = BotanicalIdentityMatch.objects.filter(release=release, provider="inat-open", state="confirmed",
                                                     evidence__snapshot=snapshot)
    db.execute("CREATE TEMP TABLE IF NOT EXISTS priority (taxon INTEGER PRIMARY KEY)")
    db.execute("DELETE FROM priority")
    db.executemany("INSERT OR IGNORE INTO priority VALUES (?)", (
        (external,) for external in mapping.filter(source_id__in=preferred).values_list("external_id", flat=True)
    ))
    db.commit()
    rows = db.execute("""
        WITH ranked AS (
            SELECT c.*, photographer.credit,
                row_number() OVER(PARTITION BY c.taxon ORDER BY c.position, c.year DESC,
                    min(c.width,c.height) DESC, c.id DESC) AS place,
                count(*) OVER(PARTITION BY c.taxon) AS abundance
            FROM candidate c JOIN contributor photographer ON photographer.id=c.contributor
            WHERE photographer.credit != ''
        )
        SELECT ranked.* FROM ranked LEFT JOIN result ON result.photo=ranked.id
        LEFT JOIN priority ON priority.taxon=ranked.taxon
        WHERE place<=? AND (result.photo IS NULL OR result.state='retry')
        ORDER BY priority.taxon IS NULL, place, abundance DESC, year DESC, ranked.id DESC LIMIT ?
    """, (per_taxon, limit)).fetchall()
    resolved = dict(mapping.filter(external_id__in={str(r[8]) for r in rows}).values_list("external_id", "source_id"))
    taxa = {t.source_id: t for t in BotanicalTaxon.objects.filter(release=release, source_id__in=resolved.values())}
    client = ProviderClient()
    outcomes = []
    for photo, observation, _, extension, code, position, _, _, external, _, credit, *_ in rows:
        taxon = taxa.get(resolved.get(str(external)))
        if not taxon:
            continue
        candidate = MediaCandidate(
            "inaturalist", str(photo), f"{ORIGIN}/photos/{photo}/original.{extension}",
            f"https://www.inaturalist.org/photos/{photo}", credit, LICENSES[code],
            {"name": taxon.name, "taxon_id": external, "observation_uuid": observation,
             "quality_grade": "research", "snapshot": snapshot, "license_code": code,
             "position": position, "bulk_metadata": True},
        )
        asset = qualify(taxon, candidate, client)
        state = asset.state if asset.source_id == taxon.source_id else "duplicate_mapping"
        with db:
            db.execute("REPLACE INTO result VALUES (?, ?, ?, ?)", (photo, state, asset.pk, asset.reason))
        outcomes.append({"asset": asset.pk, "species": taxon.name, "photo_id": photo, "state": state, "reason": asset.reason})
        if state == "retry" and client.blocked_until:
            break
    return {"requests": client.requests, "bytes": client.bytes, "outcomes": outcomes}


def report(db):
    return {
        "checkpoints": {key: {"rows": rows, "bytes": size, "complete": bool(full), "staged": bool(done)}
                        for key, rows, size, full, done in db.execute(
                            "SELECT kind, rows, bytes, complete, done FROM checkpoint ORDER BY kind")},
        "eligible_observations": db.execute("SELECT count(*) FROM observation").fetchone()[0],
        "eligible_media": db.execute("SELECT count(*) FROM candidate").fetchone()[0],
        "eligible_species": db.execute("SELECT count(DISTINCT taxon) FROM candidate").fetchone()[0],
        "outcomes": dict(db.execute("SELECT state,count(*) FROM result GROUP BY state")),
    }
