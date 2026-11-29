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
