# Plantupia consumer journeys and botanical content

This continuation starts from Preview #253 at `b7e50df265363647afa51a9d152fd04c18f3ac18`, the merge candidate reviewed in [PR #337](https://github.com/omarkhair-labs/nova/pull/337). Work and measured results are tracked in [PR #338](https://github.com/omarkhair-labs/nova/pull/338). The Preview release, taxonomy import, activation, and server-side media transfer are separate operations.

## Interaction reference and baseline

The original twelve privately supplied Planta screenshots were not recovered. References for the interaction audit are [Planta's first-party guide](https://getplanta.com/discover/getstartedwithplanta), [its site setup instructions](https://support.getplanta.com/how-do-i-edit-a-site/), and [its current product imagery and description](https://getplanta.com/). Compare the new build with the [actual PR #337 Android capture](https://github.com/omarkhair-labs/nova/actions/runs/46399725155/artifacts/15369658870). Review the application directly with both font scales before accepting visual quality.

| Journey | Existing behavior preserved | Refinement and acceptance |
| --- | --- | --- |
| First arrival | Account-scoped preferences and optional location | Steps scroll back to the start, distinct indoor and outdoor scenes, progress, illustration at the decision to grow or browse. Verify preferences after recreation and decline location permission. |
| Create | Same plant, space, care, identification and explicitly public Circle destinations | One authored plant entry and visually grouped controls. Opening a destination still dismisses the sheet first. |
| Space and plant | Real permission checks, draft handoff, original account and space ownership | Fourteen place template symbols and original indoor and outdoor scenes. Large text gets a single-column layout with the same options. Fill a custom place, assign a plant, create another space from an interrupted draft, and verify the original plant fields return. |
| Botanical library | Scoped reviewed catalog, exact names, attributed images and active taxonomy search | Two visible photographic lead collections, secondary collections, category reset, explicit search fallback, and a keyboard search action. Test both known-name and synonym search. |
| Botanical profile | Existing sources, reviewed guide contract and species addition | Direct jumps to actual growing facts, care, and botanical identity. Knowledge without a reviewed guide keeps its source links and stays distinct. |
| Plant health | Two-photo, explicitly submitted identification; sourced symptom entries | Clear two-photo language, honest retry and library recovery, visible symptom expansion. Hosted recognition depends on its service; the loopback app exercises the availability and fallback states. |
| My plants, places, and photos | Real plant records, private scope and archive write restrictions | Places without a photograph get an environment illustration. Photo history uses the already authorized event page, reuses the existing full-photo viewer, and keeps pagination and text matching. |
| Care | Existing schedule date, notifications and paired outcomes | A completed task has a dedicated confirmation label and still creates a real linked outcome. Calendar and reminder behavior remain within the existing service. |

The loopback native suite uses synthetic accounts and a labeled test image to exercise actual upload and viewing. It uploads the source PNG captures and, where the emulator encoder works, actual screenrecord MP4 clips. Hosted QA APKs are separate artifacts and retain the Preview #253 origin.

## Botanical continuation

Resume the November 27 iNaturalist snapshot from the saved November 30 checkpoint. A working set of accepted exact names and provider IDs can be restored independently of the full Preview taxonomy. The tested inputs are WCVP v16 SHA-256 `d32ea2b3a85e489b14e83bcc9eae7274532e1d113753f7be290d4b2dfde573fa` and iNaturalist taxa SHA-256 `5f6da0abd757044c140f82b909aa2dde6bf80bcfec05a96fd8638684fb71d69c`.

- The acquisition queue prioritizes further cultivated species and regional examples. A terminal bad photo cannot prevent eligible alternatives of the same species from being selected.
- Choose the documented [iNaturalist large variant](https://github.com/inaturalist/inaturalist-open-data) only if the metadata predicts enough usable pixels. Fall back to the original when the provider thumbnail is absent or unusable. The same image validation, deduplication, source identity and provenance still apply.
- Qualify candidate photographs through the existing pipeline. Keep the source photo credit, original photo page, license and WebP transformations. Publish a representative in the isolated catalog only after visual screening and live per-photo license, observation and taxon checks. Existing approved primary photos stay in place.
- Authored care notes follow the existing versioned editorial workflow and stay draft until an authorized Plantupia reviewer verifies them. Acquired photos, approved media, new illustrated species, common names, care drafts and published care profiles are measured independently.
- Preserve the checkpoint SQLite snapshot, exported botanical metadata and media files. Do not load fixture primary keys into a live database. Reconcile content by accepted WCVP and provider/photo IDs in the separately scheduled Preview transfer.
