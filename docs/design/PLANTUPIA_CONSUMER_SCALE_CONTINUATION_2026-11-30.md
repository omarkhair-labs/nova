# Plantupia consumer and botanical content continuation

This work starts from [PR #335](https://github.com/omarkhair-labs/nova/pull/335) at `0c819ad934dd224c20fe11b5dd4fa5c5401e4a65`, stacked on #334. Review the exact current build and measured evidence in [PR #336](https://github.com/omarkhair-labs/nova/pull/336).

## Screen register

The baseline screenshots are the [rendered #335 Android archive](https://github.com/omarkhair-labs/nova/actions/runs/46300564294/artifacts/15326271540). The 12 original Planta attachments were absent from the resumed workspace and searches did not locate them. [Planta’s published workflow](https://getplanta.com/discover/getstartedwithplanta) was used to check the supported sequence for search or identification, an existing or new place, and accessing care from private plant records. Visual comparison with the original attachments is pending.

| Surface | Kept | Removed or merged | Refined | Native verification |
| --- | --- | --- | --- | --- |
| Central Create | One existing native sheet with plant, identification, space, care and intentional Circle actions | Repetitive per-action descriptions | Icon-led rows, primary plant emphasis, and dismiss animation before route changes | Compare capture 03 |
| Add Space | Existing private ownership, known environments, custom names, owner write checks, room tools | Undifferentiated template chips | Illustrated environment choice, icon-led templates, optional notes, save or continue straight to Add Plant | Compare capture 29 and new capture 33 |
| Add Plant | Existing scoped write, personal label, optional photography and identity verification distinctions | Mandatory space-first step when the user has no species selection and no space | Photographic species results with global fallback, distinct identification entry, and in-place space creation that returns to the saved draft | Compare capture 30 and new capture 34 |
| Botanical Library | Paginated illustrated and global discovery, filtering, recent history, profile links | Plain default collection chips | Photographic curated collection rail, name hierarchy and review indicators based on actual guide publication | Compare capture 27 |
| Species profile | Existing Add to My Plants action, known facts, reviewed guidance and per-rank attribution | Single-photo limitation for profiles with approved secondary photos | Selectable gallery with the current image’s rights. New approved alternatives are served without replacing a curated primary photo | Compare capture 28 and API tests |
| Onboarding | Optional location, local permissions, preference ordering and skip | Plain growing-preference chips | Illustrated indoor/outdoor choices with accessible multi-select and garden preference | Compare capture 26 and the growing-preference step |
| Today and My Plants | Existing private records, task scheduling, plant history, leave-draft protections and room tools | Shared space permissions stay explicit | Entry to improved Create and first-plant journeys | Compare existing Today/Plants captures and care-task journey |
| Health | Existing visual issue references, sourced symptoms and two-photo identification | Explanatory dead end when identification is unavailable | Direct link to the botanical library from the unavailable state | Compare capture 32 |

The Android QA target still uses Preview #253 by default. Local-emulator and USB override artifacts are separate and have different runtime targets.

## Reproducible bulk staging

Use the activated WCVP v16 release and the existing `plantupia_inat_open_index` command for the iNaturalist taxonomy from 2026-11-27. The official [metadata specification](https://github.com/inaturalist/inaturalist-open-data/tree/main/Metadata) describes the photo, observation and photographer joins. Read only matched plant observations of research grade. Media requires CC BY or CC0, usable dimensions, photographer credit, an active species mapping and the existing image validation before entering the review queue.

The run staged a verified 512 MiB prefix each of observations and photos and the complete photographer table from the same dated snapshot. It scanned 11,816,795 observation rows, 12,803,353 photo rows and 1,438,411 contributor rows. It found 687,246 eligible image references across 25,483 mapped species. These are metadata candidates. See the PR description for measured downloads, resulting file sizes and reviewed coverage.

| Source | ETag | Full compressed bytes |
| --- | --- | ---: |
| observations | `402c6f958d082b143c57ded2fdf89fd9-27` | 13,930,099,036 |
| photos | `eed724bb07784f2f2096186db0d8be33-41` | 21,475,001,069 |
| observers | `bf578c1f129a0e3291b98f4596f4d271` | 18,195,941 |
| taxa | `cb790c5b804ca6f5327f09b0fa705bb7` | 40,348,764 |

The operator manifest is a JSON object keyed by `observations`, `photos`, and `observers`. Each entry contains `path` to that local `{name}.csv.gz`, the official `etag` and `partial` (a boolean). For a bounded prefix, use a byte range starting at zero, check an HTTP 206 response and verify Content-Range and ETag against the manifest. Download extensions from the same pinned object, append to a complete copy atomically and run stage again. Replaying the join reuses prior acquisition outcomes. Retain the checkpoint with its source manifests. If the ETag changes, use a new named snapshot and a separate checkpoint.

```sh
python manage.py plantupia_inat_open_media stage --checkpoint media-index.sqlite3 --snapshot 2026-11-27 --manifest manifest.json
python manage.py plantupia_inat_open_media acquire --checkpoint media-index.sqlite3 --snapshot 2026-11-27 --limit 45 --per-species 2
python manage.py plantupia_inat_open_media status --checkpoint media-index.sqlite3 --snapshot 2026-11-27
```

Provider throttles are persistent. Visually review qualified variants, recheck the current observation UUID, taxon and individual photo license with `plantupia_botanical_enrich audit`, then pass inspected asset IDs to its existing approval workflow. Store licensed WebP variants on object storage and retain a per-photo record of title, creator, URL, license, and modifications. A verified image or sourced botanical fact does not imply a reviewed care guide. The existing versioned, staff-reviewed publication step controls what reaches the personal care engine.

## Preview #253 rehearsal and gates

Live probes reached `/api/v1/health/` and confirmed HTTP 401 for anonymous plants, spaces, and species-library requests. The taxonomy route returned 404. The health payload supplies service name and reachability. The runtime Git SHA, authenticated account access, actual migration graph and active media bucket require authorized deployment access to verify. See the staged [#253 operations notes](../PLANTUPIA_QA_253_OPERATIONS_RECOVERY_2026-10-30.md).

1. In Coolify, identify **only** the existing Preview #253 service, running image digest and Git SHA. Have an authorized operator confirm the QA database/Redis resources, storage prefix, and the absence of production routes in the proposed rollout. Record deployment and migrations using names/status only.
2. Confirm available database and object-storage capacity for two retained WCVP releases, WAL and indexes. Confirm point-in-time recovery options. During a maintenance window, take a restricted custom or directory-format PostgreSQL backup, a scoped bucket inventory and versioned backup of media. Keep app credentials and private data in the existing approved backup location. Record checksums and no credential values. [PostgreSQL restore reference](https://www.postgresql.org/docs/current/app-pgrestore.html).
3. Restore the backup into a separate isolated target. Check row totals and representative relationships for existing accounts, spaces, plants and history. Validate scope and read access with a designated QA account. Inspect `showmigrations --plan` and apply only the candidate migrations on the restore. Import WCVP into an inactive snapshot and confirm checksum, status, indexes and coverage. Reconcile the candidate overlay against the restored data before approving activation.
4. Upload reviewed WebPs only to the botanical prefix. Verify variant dimensions and content types, original photo attribution, immutable URLs and cache behavior from the candidate runtime. Keep candidate media private until published in the backend. Test authenticated App-to-API interactions using the HTTPS #253 build, VPN/USB independent.
5. Retain the previous runtime image, previous active taxonomy release, retained media, and the backup captured immediately before the verified cutover. For an activation issue, select the prior prepared taxonomy release and revert the runtime image while preserving later account writes on the compatible schema. For a database-integrity issue, freeze writes first and assess the recorded backup and any later transactions before restoring. Confirm old and new release counts after rollback.

A disposable PostgreSQL rehearsal generated a custom-format backup, restored it into a second database and verified a fixture account, its scoped space, specimen/species foreign key and care event. Anonymous inventory access returned 401 and the fixture member could read its restored record. This rehearsal used synthetic accounts. Production Nova and Google Play are outside these operations.
