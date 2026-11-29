# Plantupia consumer experience continuation

Baseline: [draft PR #333](https://github.com/omarkhair-labs/nova/pull/333), integration branch at `6d28073f624d1fa17e71e920e1891aae6de1e058`. Local clone started clean. Default branch `master` was at `fdc2c29a`; the separate Flutter experiment is outside the native continuation. Baseline [Nova CI](https://github.com/omarkhair-labs/nova/actions/runs/45943639079), [native craft](https://github.com/omarkhair-labs/nova/actions/runs/45943639111), [core roots emulator](https://github.com/omarkhair-labs/nova/actions/runs/45943639037) and [public web](https://github.com/omarkhair-labs/nova/actions/runs/45943639031) succeeded.

Reviewed 12 functional references covering arrival, preferences, first plant, visual species search, Home, symptom browsing, identification, space templates and the central add menu. Plantupia's existing native layouts, type, tokens and original imagery inform visual decisions.

| Existing surface | Decision | Implementation boundary |
| --- | --- | --- |
| Startup, Welcome, login, registration, reset, Terms, Privacy | Keep and extend arrival | Existing credentials, login generation and state restoration |
| Today masthead, notices, approved inspections, care calendar, specimen portrait | Keep and simplify | Existing scheduled check-ins and private records |
| Today add/record buttons, first-space panel, collection header and space add buttons, inline self-service buttons | Merge repeated entry points | Keep one direct empty-state invitation and the global add surface |
| Create hub, private observation/question selection, public post composer | Move everyday actions into add sheet | Keep the contextual public composer and Circle engines |
| Plants collection, space switcher, gallery/list/search, photos, archive | Keep; give spaces their own view | Existing collection data, active/archive state and permissions |
| New private space, free-form space details, plant creation and delivery handover | Simplify | Existing ownership, handover tokens and photo/picker drafts |
| Space editor, room study, daylight, ambient readings, floor survey | Relocate behind the selected space | Preserve current feature flags and spatial API |
| Species picker and reviewed guide | Keep inline picker; expose dedicated library and profile | Keep published care guidance and add taxonomy references independently |
| Plant Overview, Care, check-in editor, History, Photo Time Lens, visits, inspections | Keep | Existing private specimen and evidence models |
| Ask, two-photo identification, manual issue exploration | Relate through Health | Preserve existing opt-ins and make uncertainty visible |
| Schedule, follow-ups, care history, notifications | Keep and evaluate task gaps | Current care is event/follow-up based; independent recurring tasks are absent |
| Shop, cart, checkout, quotes, orders, plans, service, profile | Keep accessible outside the everyday plant loop | Preserve authorized commerce, delivery and service routes |
| Circle, public feed, People, public profiles, post detail/comments, discovery, Pulse, Tonight | Keep secondary | Preserve existing publishing, consent and moderation |

## Baseline catalog

`library/species/` is authenticated and pages 25 published-guide species. It searches scientific names, keys and alias names. The detail endpoint returns a reviewed guide. There are no shipped production taxonomy rows, categories or photo credits in migrations. QA seeding is synthetic. Actual hosted inventory needs a read-only deployment-side count before reporting production coverage.

## Integrated branch

[Draft PR #334](https://github.com/omarkhair-labs/nova/pull/334) is stacked on #333. Its first implementation commit is `e89c0ee7657fac3bf095b8bf7c5fdb120a4f2968`. This draft is suitable for disposable verification and review.

| Slice | Implemented |
| --- | --- |
| 00 | Repository, PR, native routes, API and reference audit above |
| 01 | Central native action sheet, Library and Health roots, contextual Shop and Circle, fewer duplicated create actions |
| 02 | Post-registration onboarding, optional growing preferences, manual area or approximate device location, resumable steps, skip and three real starting actions |
| 03 | Paginated species search, eleven overlapping category filters, curated collections, account-local recents, credited photography and externally sourced horticultural links |
| 04 | Dedicated species pages, a handoff into the existing personal plant composer, normal indoor and outdoor templates, custom spaces, private relocation, and collection views |
| 05 | Existing Today check-ins and calendar, scheduled care tasks using the same private event history, date changes, completion and existing notification opt-in, plus recent observations |
| 06 | Health root, part filters and seven source-based symptom references with six credited images. Guided photo identification uses the existing opt-in two-view engine |
| 07 | Room and light studies are reached through a selected space. Personal Care and History still lead into inspections, photo comparison, observations and Ask where enabled |
| 08 | Reuses Plantupia's native typography, colors, art and Compose components. Instrumentation exercises consumer paths on the disposable backend |

## Catalog coverage and provenance

On a newly migrated disposable SQLite database the starter catalog has **42 species**, **42 taxonomy identifiers**, **41 credited photographs**, **42 common names**, **32 links to species-specific NC State Extension information**, and **zero seeded published Plantupia care guides**. Existing published guides and stable species keys take priority when importing into a database with existing data. The library and the care guide APIs keep a botanical reference separate from verifying an individual plant.

Category counts overlap. Indoor 19, outdoor 26, succulents 9, cacti 4, flowering 14, trees 7, herbs 6, climbers 7, ferns 3, edible 14 and tropical 15. Category labels are browsing filters. They do not authorize consumption or prescribe growing conditions.

- GBIF supplied matched taxonomy and classification. The starter import uses frozen matched identifiers and source links. GBIF's current documentation recommends the Taxon API for future ingestion. [GBIF technical documentation](https://techdocs.gbif.org/en/openapi/)
- The iNaturalist photo records are individually licensed CC0 or CC BY. Each photo has its source, license and credit in the app. Image selection was visually checked against alternatives. [iNaturalist media licensing](https://help.inaturalist.org/en/support/solutions/articles/151000169918-can-i-use-the-photos-and-sounds-that-are-posted-on-inaturalist-)
- Wikimedia Commons was evaluated as an alternate image source. Its license and attribution are per file. [Wikimedia Commons reuse](https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia/en)
- Kew supplied the accepted hybrid name for Chinese hibiscus. Kew's dataset-specific terms govern future material reuse. The app links out to verified species pages in NC State Extension's toolbox. [Kew terms](https://www.kew.org/science/collections-and-resources/data-and-digital/terms-of-use) · [NC State Extension Plant Toolbox](https://extensiongardener.ces.ncsu.edu/extension-gardener-plant-toolbox/)
- The health references use the University of California IPM and University of Maryland Extension. The photographs are examples of identified pests or fungi, independent of a user's plant. [UC IPM houseplant problems](https://ipm.ucanr.edu/home-and-landscape/houseplant-problems/) · [Maryland Extension indoor plant problems](https://extension.umd.edu/resource/diagnose-indoor-plant-problems/)

## Verification and open acceptance

- Local Django Accounts and Plants suites: 693 tests, 679 passed and 14 skipped under disposable SQLite. The focused final calendar, library and consumer contract run passed all 16 tests. Includes catalog paging, alias search, reference identity, room compatibility, task scheduling/completion and relocation privacy. Local Django check, migration drift, design-system checks, and whitespace checks are part of this branch's verification.
- The first [Nova CI run](https://github.com/omarkhair-labs/nova/actions/runs/46292543213) surfaced an outdated navigation architecture rule. The first [native craft run](https://github.com/omarkhair-labs/nova/actions/runs/46292543214) surfaced two Kotlin compile errors. The follow-up aligns the architecture rule with the new roots and fixes both compile errors.
- Device evidence and remaining acceptance are tracked on PR #334. Available local backend results apply to disposable data. The production catalog size, production provider activation and existing live accounts require environment-specific verification.
- In-app care and habitat coverage remains bounded by existing published guide records. The app has no live weather provider, invitation-backed care sharing, or independently reviewed new care-guide corpus in this branch. Native dark-theme parity and a larger real-specimen photo identification validation remain open.

## Follow-up verification work

Commit `f074e0051f0b5e23f1c7f71e0da740bd050f5347` fixed the first compile and architecture failures. Its [native craft run](https://github.com/omarkhair-labs/nova/actions/runs/46292959944) and [emulator run](https://github.com/omarkhair-labs/nova/actions/runs/46292959965) both progressed through native assembly to emulator testing.

The Android build bundles optimized WebP copies of the 41 catalog and six health reference photos. The assets carry a per-photo credited manifest, and the native detail pages link to the photographer's source and license. This lets the photos render on the network-isolated QA emulator while Django serves the catalog through loopback. The app still needs authenticated catalog data for browsing and private saves.

The care calendar now projects all pending items in the period from the existing event rows, including multiple tasks for one plant, and keeps completed items in Living History. Plant relocation locks the private source and destination consistently and checks membership after taking those locks.

The nominal emulator pass for `f074e00` passed the customer navigation, room/daylight/capture and recorded-calendar journeys. Its two failing locators targeted the typed search field and the single space from the Plants view. The tests now tap the actual search result and use the Spaces view. The original run captured their preceding screens and the new onboarding and Library arrival. The PostgreSQL backend job for that commit passed in [Nova CI](https://github.com/omarkhair-labs/nova/actions/runs/46292959881).
