# Plantupia global botanical infrastructure

## Integration

- Base [consumer PR #334](https://github.com/omarkhair-labs/nova/pull/334), exact base head `2e57f1c458f5ca020591010fe78d6ba5eabb1fab`. The consumer branch is stacked on [integration PR #333](https://github.com/omarkhair-labs/nova/pull/333).
- Integration branch `feature/plantupia-global-botanical-infrastructure-20261129`.
- Baseline GitHub Actions passed [Nova CI](https://github.com/omarkhair-labs/nova/actions/runs/46295498308), [native craft](https://github.com/omarkhair-labs/nova/actions/runs/46295498347), and [core roots](https://github.com/omarkhair-labs/nova/actions/runs/46295498323).
- All imports and source acquisition ran in a disposable local environment. Production and Google Play were untouched.

## Sources and measured initial coverage

| Source | Release and use | License |
| --- | --- | --- |
| [WCVP DOI](https://doi.org/10.34885/egs6-cp24) | Kew native WCVP v16, June 2026. Name, taxonomic status, accepted and parent IDs, IPNI/POWO identifiers, native range, life form, climate, and distribution. SHA-256 `d32ea2b3a85e489b14e83bcc9eae7274532e1d113753f7be290d4b2dfde573fa`. | [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/) |
| [WCVP GBIF distribution](https://doi.org/10.15468/6h8ucr) | Alternative Darwin Core Archive. | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| [World Flora Online](https://zenodo.org/records/20782718) | June 2026 Catalogue of Life data package. Supplementary higher ranks through an exact, unambiguous accepted family join. SHA-256 `75f1ad1f371978c9e46f3044152c07ed276fe57be9fb9a15b3621b19cf231987`. | [CC0](https://creativecommons.org/publicdomain/zero/1.0/) |
| [GBIF v2 matcher](https://techdocs.gbif.org/en/openapi/v1/species) | Strict Plantae species matches, demographic details excluded. Store provider name, ID and matching evidence. | Individual provider-record provenance |
| [iNaturalist open data](https://github.com/inaturalist/inaturalist-open-data/tree/main/Metadata) and [API](https://www.inaturalist.org/pages/api+reference) | Bounded research-grade candidate batches, exact species, and per-image license and attribution. The open metadata snapshots are the larger-scale acquisition route. | Initially accept per-image CC0 or CC BY 4.0 |
| [Wikidata licensing](https://www.wikidata.org/wiki/Wikidata:Licensing) and [Commons reuse](https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia) | Exact taxon claim, attributed structured common names and linked photographs. | Wikidata claims CC0. Per-file license controls Commons reuse. |

The Kew archive and the PostgreSQL import agree on 1,448,984 names, including 365,813 accepted Species, 14,159 accepted Genus, 880,359 synonyms across all ranks and 573,643 Species-rank synonyms. PostgreSQL contains 1,995,338 distribution rows. The import recorded 7,364 synonym links without an accepted target, 1,309 distributions without a level-3 area code, zero dangling parent pointers, and zero distributions without a corresponding WCVP name. The accepted species total excludes synonyms. `plantupia_taxonomy status` prints the complete rank/status histogram.

The original 42 catalog entries and their internal IDs, image credits, care records and personal relationships were retained. Linking attached 41 exact WCVP IDs and quarantined one unresolved entry. The first bounded GBIF run confirmed six of 14 records and quarantined eight. The iNaturalist run qualified 39 of 42 candidates across 14 species and quarantined three. Qualified candidates require representative-image review before publication. The 20,000 illustrated and 5,000 reviewed-profile targets remain separate.

## Operational sequence

1. Run the Django migrations in isolation. Download the versioned files to a data volume outside Git and confirm their published source and hashes.
2. Run `python manage.py plantupia_taxonomy dry-run --archive /data/wcvp-v16.zip`. Import the same file with `import`, using `--batch-size` or `--batch-limit` if needed. Rerun the unchanged command to resume from committed checkpoints.
3. Inspect `plantupia_taxonomy status`. Build higher classification with `plantupia_taxonomy classify --archive /data/wfo-2026-06.zip`, then repeat with `--apply` against the prepared release. Activate with `plantupia_taxonomy activate --release wcvp-16`. To undo activation, run `plantupia_taxonomy rollback --release PREVIOUS_PREPARED_RELEASE`. A change of active release leaves customer plant IDs and history in place.
4. Run `plantupia_botanical_enrich link` for a preview, then `link --apply`. Review unmatched rows in Django Admin before assigning any IDs.
5. Schedule bounded `plantupia_botanical_enrich run --providers gbif --resume --limit 12` or a source-specific batch. Use `--area EGY` for the Egypt level-3 region or repeat `--name` for horticultural priorities. Jobs hold a PostgreSQL advisory lock, persist per-release outcomes, rate-limit each provider, and stop a batch after a retryable provider exception. Retry states remain eligible for the next run. For long-term iNaturalist throughput use its monthly Open Data TSV export and work with the provider before increasing request volumes.
6. Inspect candidate images and credits in Django Admin, then use the explicit representative-selection action or `approve --asset ID`. Run `audit` to revalidate recorded licenses and add `--apply` to withdraw uncorroborated candidates. Check `coverage` for licensed-media bytes, queued/quarantined outcomes, confirmed matches, sourced field counts and published-care coverage.
7. Use the existing storage backend with the separate botanical prefix, or set `PLANTUPIA_BOTANICAL_MEDIA_ROOT` for a disposable filesystem. `PLANTUPIA_BOTANICAL_CDN_BASE` is an HTTPS origin for the public botanical media route. The media route serves only approved primary assets. It supports WebP sizes 160, 360 and 960, ETag revalidation and a one-day shared cache. Purge the CDN on withdrawal if the CDN holds a cached copy.
8. Set the job schedule in the chosen deployment environment only after staging validation. Use `plantupia_botanical_benchmark` against the activated release to compare request latency, index use and database size after each import.

## Product and safety boundaries

The illustrated Android library retains its existing collections, editorial design, credit links and Add Plant entry point. The wider taxonomy becomes visible when a release is active and searches scientific names, scientific synonyms and sourced common names. Native profiles separate Kew/WFO/GBIF reference facts from in-app published guides. Existing care review and publication remain staff controlled. Global taxonomy records are materialized into the existing stable species table only when an authorized specimen selects one or a staff reviewer approves its first photo.

There is no target claim for universal care fields or photographs. Where peer-reviewed or appropriately licensed data is absent, the profile leaves the field unavailable. The existing NC State Extension links remain external references. The global pipeline does not import care text from those references.

## Remaining evidence and work

The integration branch documents the live PostgreSQL counts and bounded provider runs here. Collect final exact-head CI, emulator, benchmark, storage and license-audit results during integration. Scale acquisition using the iNaturalist open snapshot, continue regional review, and establish an appropriately licensed, expert-reviewed guidance program for the 5,000-profile target.
