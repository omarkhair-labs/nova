# Plantupia global botanical infrastructure

## Integration

- Base [consumer PR #334](https://github.com/omarkhair-labs/nova/pull/334), exact base head `2e57f1c458f5ca020591010fe78d6ba5eabb1fab`. The consumer branch is stacked on [integration PR #333](https://github.com/omarkhair-labs/nova/pull/333).
- Integration branch `feature/plantupia-global-botanical-infrastructure-20261129`.
- Baseline GitHub Actions passed [Nova CI](https://github.com/omarkhair-labs/nova/actions/runs/46295498308), [native craft](https://github.com/omarkhair-labs/nova/actions/runs/46295498347), and [core roots](https://github.com/omarkhair-labs/nova/actions/runs/46295498323).
- [Draft PR #335](https://github.com/omarkhair-labs/nova/pull/335) is stacked on #334. The infrastructure commit is `54952625828e4c7e88229023006b430b4bc6e7b2`. The first native and checkpoint verification commit is `3220ed5e567635aa529fbcf91a2b5ec9bc4e8812`.
- All imports and source acquisition ran in a disposable local environment. Production and Google Play were untouched.

## Sources and measured initial coverage

| Source | Release and use | License |
| --- | --- | --- |
| [WCVP DOI](https://doi.org/10.34885/egs6-cp24) | Kew native WCVP v16, June 2026. Name, taxonomic status, accepted and parent IDs, IPNI/POWO identifiers, native range, life form, climate, and distribution. SHA-256 `d32ea2b3a85e489b14e83bcc9eae7274532e1d113753f7be290d4b2dfde573fa`. | [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/) |
| [WCVP GBIF distribution](https://doi.org/10.15468/6h8ucr) | Alternative Darwin Core Archive. | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| [World Flora Online](https://zenodo.org/records/20782718) | June 2026 Catalogue of Life data package. Supplementary higher ranks through an exact, unambiguous accepted family join. SHA-256 `75f1ad1f371978c9e46f3044152c07ed276fe57be9fb9a15b3621b19cf231987`. | [CC0](https://creativecommons.org/publicdomain/zero/1.0/) |
| [GBIF v2 matcher](https://techdocs.gbif.org/en/openapi/v1/species) | Strict Plantae species matches. Store provider name, ID and matching evidence. | Individual provider-record provenance |
| [iNaturalist open data](https://github.com/inaturalist/inaturalist-open-data/tree/main/Metadata) and [API](https://www.inaturalist.org/pages/api+reference) | Bounded research-grade candidate batches, exact species, and per-image license and attribution. The open metadata snapshots are the larger-scale acquisition route. | Per-image CC0 or unported CC BY |
| [Wikidata licensing](https://www.wikidata.org/wiki/Wikidata:Licensing) and [Commons reuse](https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia) | Exact taxon claim, attributed structured common names and linked photographs. | Wikidata claims CC0. Per-file license controls Commons reuse. |

The Kew archive and the PostgreSQL import agree on 1,448,984 names, including 365,813 accepted Species, 14,159 accepted Genus, 880,359 synonyms across all ranks and 573,643 Species-rank synonyms. PostgreSQL contains 1,995,338 distribution rows. The import recorded 7,364 synonym links without an accepted target, 1,309 distributions without a level-3 area code, zero dangling parent pointers, and zero distributions without a corresponding WCVP name. The accepted species total excludes synonyms. `plantupia_taxonomy status` prints the complete rank/status histogram.

| Rank | Accepted | Synonyms |
| --- | ---: | ---: |
| Species | 365,813 | 573,643 |
| Subspecies | 27,942 | 43,525 |
| Variety | 25,725 | 192,048 |
| Genus | 14,159 | 20,807 |
| Form | 633 | 40,394 |
| All ranks | 434,691 | 880,359 |

Other source statuses total 133,934 records. The complete totals by status include 48,723 illegitimate, 38,571 unplaced, 37,317 invalid, 4,391 artificial hybrids, 2,271 orthographic, 1,452 local biotypes and 1,209 misapplied.

### Coverage by layer

| Layer | Actual local result |
| --- | --- |
| Higher taxonomy | World Flora Online classified 455 WCVP families and supplied an order for 365,811 of 365,813 accepted species. Cochlospermaceae and Thismiaceae had no unique usable order in the exact-family join. |
| Existing catalog | All 42 original species records stayed in place. Attached 41 WCVP IDs. Set aside `Nephrolepis exaltata` for review because Kew uses Polypodiaceae and the existing GBIF reference uses Nephrolepidaceae. Tests cover existing specimen foreign keys through a rename, accepted-ID change and rollback. |
| Cross-provider identity | The bounded GBIF batch confirmed 6 of 14 and quarantined 8. The official iNaturalist Open Data taxonomy from 2026-11-27 supplied 285,019 active plant species names, 259,258 unambiguous accepted WCVP matches, 4 ambiguous WCVP targets and 25,759 iNaturalist taxa lacking an exact accepted WCVP name. The iNaturalist gzip SHA-256 is `5f6da0abd757044c140f82b909aa2dde6bf80bcfec05a96fd8638684fb71d69c`. |
| Illustrated catalog | 54 species with photos. That includes 41 existing illustrated entries and 13 new representative iNaturalist photos. All 13 new photos were visually inspected and their licenses rechecked at source. Another 26 iNaturalist candidates remain qualified and 3 were quarantined for resolution. Commons contributed 1 qualified and license-audited candidate, with 13 quarantined. 8,780,532 bytes of WebP variants were generated across all 40 qualified/approved assets. |
| Sourced knowledge | WCVP native range on 365,804 accepted species, life form on 279,081, climate on 338,942. Wikidata supplied 28 versioned common name records across 11 species, including 25 English and 3 Arabic. These are sourced reference fields. |
| Reviewed care | Zero published care guides in the isolated base database and zero newly published care guides. Existing guide content and approvals are carried by the same tables. The app retains existing vetted external NC State Extension links. |

The [published iNaturalist sample](https://www.inaturalist.org/photos/440618779) illustrates the proof chain. The Ficus lyrata photograph is credited to Eric Knight under CC BY 4.0. The variant route served all three actual images from a disposable S3-compatible bucket and returned HTTP 304 for each matching ETag. The CDN origin and URL contract were checked in isolation.

### Real-data verification and benchmarks

- PostgreSQL 16.2 imported an initial 20,000-record checkpoint and resumed the pinned source to completion. A clean second import took 69.86 seconds, with 153.5 MiB peak Python child RSS. Dry run took 18.83 seconds and a repeat of the prepared archive took 1.36 seconds. Taxon and distribution tables plus indexes occupied 1,152,458,752 bytes. The two imports reconciled with the archive.
- Rollback was verified with the actual [Kew WCVP v13 archive](https://doi.org/10.34885/0yex-xv26), SHA-256 `198ff3100db16e27c51632b70448faf2bb8ff2c1994ea27efde7e7602ade73bb`. That snapshot imported 1,431,677 names, including 360,064 accepted species and 870,674 synonyms. Switching to v13 and back to v16 preserved the Monstera specimen's species foreign key and slug. The active local release is v16.
- Authenticated API proof against the full imported dataset returned two non-overlapping 25-result pages for Quercus, resolved Pothos aureus to Epipremnum aureum, and found Ceratonia siliqua from the Arabic prefix `الخر`. A disposable user added unillustrated Quercus robur with WCVP key `wcvp-174750`. The specimen remained user-selected. The transaction was rolled back after verification.
- Thirty-five warm requests per term measured the API through Django and DRF JSON rendering. P95 values were 14.04 ms for Quercus, 8.32 ms for Monstera, 5.52 ms for Pothos aureus, 8.69 ms for Vachellia, 7.66 ms for the Arabic prefix, and 3.86 ms for a miss. PostgreSQL used `botanic_name_prefix`. These timings exclude mobile-network latency.
- The local PostgreSQL suite passed 696 tests. Hosted PostgreSQL 17 passed 697 tests at `101f4cc2df4035481130cc14e684970f4321ff98` with the accepted-ID regression added. The [PR checks](https://github.com/omarkhair-labs/nova/pull/335/checks) report the exact-head hosted results and link the native evidence artifacts.
- The Android instrumentation uses two attributed WCVP v16 records for reproducible native synonym discovery, profile imagery, credit, and Add Plant. This fixture is separate from the full local PostgreSQL import.

## Operational sequence

1. Run the Django migrations in isolation. Download the versioned files to a data volume outside Git and confirm their published source and hashes.
2. Run `python manage.py plantupia_taxonomy dry-run --archive /data/wcvp-v16.zip`. Import the same file with `import`, using `--batch-size` or `--batch-limit` if needed. Rerun the unchanged command to resume from committed checkpoints.
3. Inspect `plantupia_taxonomy status`. Build higher classification with `plantupia_taxonomy classify --archive /data/wfo-2026-06.zip`, then repeat with `--apply` against the prepared release. Activate with `plantupia_taxonomy activate --release wcvp-16`. To undo activation, run `plantupia_taxonomy rollback --release PREVIOUS_PREPARED_RELEASE`. A change of active release leaves customer plant IDs and history in place.
4. Run `plantupia_botanical_enrich link` for a preview, then `link --apply`. Review unmatched rows in Django Admin before assigning any IDs.
5. Schedule bounded `plantupia_botanical_enrich run --providers gbif --resume --limit 12` or a source-specific batch. Use `--area EGY` for the Egypt level-3 region or repeat `--name` for horticultural priorities. Jobs hold a PostgreSQL advisory lock, persist per-release outcomes, rate-limit each provider, and stop a batch after a retryable provider exception. Retry states remain eligible for the next run. For the large iNaturalist crosswalk, run `plantupia_inat_open_index --archive /data/taxa.csv.gz --snapshot YYYY-MM-DD --sha256 CHECKSUM`, then add `--apply`. It streams the authorized official gzip into PostgreSQL and records unique mappings and quarantines as one transaction.
6. Inspect candidate images and credits in Django Admin, then use the explicit representative-selection action or `approve --asset ID`. Run `audit` to revalidate recorded licenses and add `--apply` to withdraw uncorroborated candidates. Check `coverage` for licensed-media bytes, queued/quarantined outcomes, confirmed matches, sourced field counts and published-care coverage.
7. Use the existing storage backend with the separate botanical prefix, or set `PLANTUPIA_BOTANICAL_MEDIA_ROOT` for a disposable filesystem. `PLANTUPIA_BOTANICAL_CDN_BASE` is an HTTPS origin for the public botanical media route. The media route serves only approved primary assets. It supports WebP sizes 160, 360 and 960, ETag revalidation and a one-day shared cache. Purge the CDN on withdrawal if the CDN holds a cached copy.
8. Set the job schedule in the chosen deployment environment only after staging validation. Use `plantupia_botanical_benchmark` against the activated release to compare request latency, index use and database size after each import.

## Product and safety boundaries

The illustrated Android library retains its existing collections, editorial design, credit links and Add Plant entry point. The wider taxonomy becomes visible when a release is active and searches scientific names, scientific synonyms and sourced common names. Native profiles separate Kew/WFO/GBIF reference facts from in-app published guides. Existing care review and publication remain staff controlled. Global taxonomy records are materialized into the existing stable species table only when an authorized specimen selects one or a staff reviewer approves its first photo.

There is no target claim for universal care fields or photographs. Where peer-reviewed or appropriately licensed data is absent, the profile leaves the field unavailable. The existing NC State Extension links remain external references. The global pipeline does not import care text from those references.

## Remaining evidence and work

The illustrated library target is 20,000 species. The [iNaturalist bulk photo metadata](https://github.com/inaturalist/inaturalist-open-data/tree/main/Metadata) is approximately 21.5 GB compressed for this snapshot. Stage that file and the observation/observer joins in a suitable authorized environment. The present run qualifies media through bounded provider batches, confirmed against their active identities and per-image licenses. For the separate 5,000 reviewed-profile target, secure sources and review capacity for care, propagation, toxicity and health fields. The CDN contract was checked with a disposable S3-compatible store; native verification uses the isolated Android fixture. Production-sized delivery, a production cadence, CDN purge operations and live care review remain untested.
