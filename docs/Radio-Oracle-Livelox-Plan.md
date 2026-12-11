# Radio-Oracle and Livelox

**Implementation plan · December 11, 2026 · Design review complete · Live compatibility unverified**

See the [Win Codex investigation brief](Win-Codex-Condes-Brief.md) for the Windows comparison and reporting instructions. Record the findings in `docs/Win-Codex-Condes-Findings.md` on `codex/livelox-plan`.

## Review decision

**Proceed with the offline export and compatibility trial.** Start with one individual race, one map and the selected classes. Keep official scoring in Radio-Oracle. Require an accurate replay before offering a format to organizers. Neither a Condes session nor live API access is needed to build the offline preview.

| Decision | When to proceed |
|---|---|
| Shared XML export, local review and map alignment | Ready now. Preserve the generic IOF export and add a separate Livelox option. |
| Radio-O format selection | Compare full courses with controls only in a disposable Livelox event. Choose by observed class behavior. |
| Direct upload | Implement the transfer against a mock service. Test real authorization after confirming the existing client and callback addresses. |
| Existing event replacement | Keep manual until an approved test preserves the linked event, class assignments and previously recorded routes. |
| Automatic result updates | Defer until there is a reliable way to observe completion on a native client. |

**Smallest useful trial.** Give two Long runners different legal orders, for example 31, 34, 32, 35, 33 and 35, 33, 31, 32, 34. Give a Short runner 34, 33, 35. Each then visits beacon 70 and finishes. Confirm all three replays have correct start and finish, real visit order, no invented compulsory legs and no misleading penalty for Short omitting 31 and 32. Check an off-course punch separately. Failure to enforce radio rules in Livelox is acceptable for replay if the presentation is accurate and Radio-Oracle retains scoring authority. A display that falsely marks a legal route wrong fails the trial.

## Recommended first release

Let an organizer select a race and classes, supply a georeferenced base map, review exactly what will be shared, upload the event, and finish setup in Livelox. Save a link back to the correct event. Start on Windows and macOS using a shared implementation, then validate the same workflow on Android. Participants continue to record and upload their own tracks in Livelox.

**First decision to settle** — Can two competitors visit the same foxes in different orders and see a fair replay, while a third competitor’s class legitimately omits a fox? Validate that before investing in the full upload dialog. A successful XML import alone cannot answer it.

**Target for the first club trial** — An Eno River–style 2m Classic event with Long, Medium and Short classes. Use invented data first. Compare with a conventional ordered course to distinguish map or upload problems from radio-O interpretation. Keep the existing event and its participant data untouched.

## Evidence and current status

- Livelox assigned an OAuth client to the project in July 2026 and recommended IOF XML 3.0 CourseData. The project requested continued access in December. Confirm that the registration is active and that the callback addresses are approved before live testing.
- The [project roadmap](multiplatform-roadmap.md#livelox-event-export-and-integration) and [Course Designer plan](course-designer-plan.md) already support this direction. The GitHub and local Development1 revisions matched at [6b1f4c97f](https://github.com/OpenARDF/Radio-Oracle/commit/6b1f4c97f7c37be17f96b9fb64467587818519bc). The source review used that revision, independent of work in progress on SPORTident.
- [Eno River results](https://backwoodsok.org/2m-eno-river-12-5-26-results) supply the three-class example. The actual Livelox class configuration was not verified. [BOK’s 2025 championship page](https://backwoodsok.org/twenty-fourth-usa-radio-orienteering-championships-bulletin-two) links to Foxoring, Sprint, 2m and 80m examples. They show a useful end product, without establishing how those events were imported.
- Four hand-constructed, synthetic CourseData examples passed offline validation with xmllint against the bundled IOF schema. The shared and Android schemas matched. This check covered file structure only. No Condes session, live API call, application build, event change or publication was performed.

### Condes 11 file evidence

The project reviewed a reconstructed Eno River Score-O export from Condes 11.0.1. This is a different race from the December 5 radio event. The available extract contains the complete Score-2Hr course and only part of Score-4Hr. Only the complete course was analyzed.

- All 67 references resolve to distinct definitions with geographic and map positions. All 67 visits carry `randomOrder="true"`, including start S2 and finish F2. The 65 ordinary controls have point values.
- The complete two-hour portion, isolated by closing the enclosing XML elements, passed the bundled IOF schema. So did two in-memory derivatives, one with the point values and endpoint order flags removed and one containing only control definitions plus the event and map metadata. No original file was changed. These checks establish valid XML structure only.
- Use this as a comparison case. Do not copy the score values or mark radio starts, spectator passages, beacons or finishes as interchangeable with foxes. An ordinary Condes file export cannot establish what its native Livelox command sends or what appears in the viewer.
- [Radio-Oracle’s importer](../shared/src/commonMain/kotlin/org/openardf/radiooracle/shared/files/IofXmlImports.kt) rejects scored controls for traditional Orienteering, and constructs its control list from parsed courses. A controls-only file therefore cannot be verified by reimporting through this path. Compare the exported XML definitions directly with the selected control IDs, SI codes and coordinates. Preserve all required stations and exclude every unselected station. Keep the Race File as the editable source.

## What to match and where to go further

The baseline below comes from [Condes help](https://www.condes.net/onlinehelp/HIDD_EXPORT_LIVELOX_1.html) and [Livelox course documentation](https://www.livelox.com/Documentation/EventOrganisers/Courses?culture=en-US). Direct upload is documented from Condes 10.2.7 onward.

| Organizer task | Documented Condes behavior | Radio-Oracle target |
|---|---|---|
| Choose content | Select courses, optionally limit relay variants to those assigned to teams. | Select classes and see exactly which courses, controls and map will leave the device. Flag unassigned courses. Relay support lies outside the initial individual-event scope. |
| Prepare map | Requires georeferencing. Adjustable resolution defaults to 300 DPI. Transfers course artwork. | Show control alignment on the actual map, scale and effective resolution. Use a clean raster first. Add faithful vector overlays separately. |
| Name and schedule | Separate event name and optional start/end times. | Prefill local times, require a confirmed venue time zone and closing time, show publication time and check late starts. |
| Authorize and send | Browser authorization, new event or update after a prior upload, validation and retry. | Support a new or existing event through the Livelox handoff. Check existing links and unresolved uploads before retry. Verify replacement behavior separately. |
| Finish | Organizer finalizes and publishes on the website. | Reopen unfinished imports, distinguish transfer from confirmed import, offer administration and viewer links separately. |
| Review results | The documented Condes wizard covers maps and courses. | Later use Radio-Oracle’s SPORTident results and splits for matching and replay. Keep official scoring in Radio-Oracle. |

**Parity limits.** A basic IOF file lets Livelox draw symbols. It does not convey the full artwork that Condes can transfer, including cut circles, moved numbers and forbidden areas. Updating a published map or course also requires separate verification. Do not claim full Condes equivalence until those cases and relevant course types are demonstrated.

## Step-by-step delivery

### 1. Verify access and the comparison baseline

Do these in parallel with local work. Confirm the existing client’s status, approved callbacks and scope with Livelox. No Windows test report was located during this review. Use the [Windows investigation brief](Win-Codex-Condes-Brief.md) to check the installed Condes version, normal and score-course handling, what survives an update, and what appears in the browser. No need to hold up offline work for Windows.

**Exit** — Record confirmed versus undocumented behavior. Obtain a sanctioned test setup before sending synthetic data. No production event is needed.

### 2. Run the course interpretation experiment

Use one simple, asymmetric map with known start, finish and station positions. Keep the geometry, identifiers, timing and class names constant between trials. Use Livelox’s manual upload first where possible, then repeat through the API. Compare what the viewer shows, the organizer’s class settings and the saved data after reopening.

| Case | Input to try | Required observation |
|---|---|---|
| Ordered baseline | Start, 31, 32, 31, 35, finish. Two classes share a course. | Both visits to 31 retain their sequence and both classes link correctly. No repeated physical station is created. |
| Classic A | IOF courses with contiguous `randomOrder=true` foxes, followed by fixed beacon 70 and finish. Synthetic Long uses 31–35, Medium 32–35 and Short 33–35. | Look for invented legs, incorrect missing controls, lost beacon or class assignments. Two different legal orders must work. |
| Classic B | Same geography, IOF controls only. Omit courses and assignments. Supply classes separately and select Rogaining in Livelox. | Verify whether class-specific subsets, labels, start, beacon and finish can be represented. Record any required website steps. |
| Sprint | Any order 31 and 32, spectator 60, any order 81 and 82, beacon 70, finish. | Preserve the loop boundary and the required sequence between groups. Check a wrong-loop example as well. |
| Foxoring and Short | Repeat with actual format rules and differing category assignments. Include a case where nominal and physical positions differ. | Confirm which location is intended for replay and approved for disclosure. Check coverage, symbols, eligible stations and finish behavior separately. |

The four initial synthetic checks covered the first four file shapes. They did not exercise the live importer or prove shared-class handling. Livelox [specifically documents the controls-only method for score events](https://www.livelox.com/Documentation/EventOrganisers/Courses?culture=en-US). IOF permits contiguous random-order groups. The two models need separate tests. In particular, a common pool of controls cannot by itself describe which foxes a given class may omit.

**Decision** — Prefer the full class-aware file if verified. Otherwise offer a clearly identified replay-only option with a checklist of manual settings, provided the view is accurate. If it falsely prescribes an order, combines incompatible classes or misrepresents a required passage, block that combination and explain why. Never export an optimized route as a competitor’s required order. Keep scoring, eligibility and official results in Radio-Oracle.

### 3. Build a shared, offline export preview

Begin implementation from a clean, synchronized Development1 on a focused topic branch. Use reviewed pull requests for each testable increment. First produce a review screen and deterministic test output with network access disabled.

**First pull request** — Resolve selected classes into a single reviewed set of physical stations and per-class visits. Derive the definitions before suppressing course and assignment elements for controls-only output. Emptying the category list first would discard the foxes. Add tests for a class selected alone, overlapping classes, repeated visits, conflicting SI identities, distinct start locations, locked geometry and an unused station. Keep any local file export explicit because the resulting XML contains readable locations.

- Build a read-only snapshot from the saved race, selected active categories, applied control assignments and explicitly unlocked course geometry. Exclude inactive mappings, draft edits, unselected controls, ideal routes, entrants and tracking data by default. Do not pass the full Race File to a serializer for upload.
- Show race name, organizer, country, level, venue time zone, event start and end, and visibility time. Use the last scheduled start plus time limit as an editable end estimate only where applicable. Check staggered starts, local midnight and daylight-saving transitions. Send UTC timestamps together with the venue’s IANA zone. Default to publication at event end and show the organizer the resulting local time.
- Show a class-by-class table with control codes, fox labels, allowed order, omissions, required passages, map coverage and any information lost in translation. Preserve stable control IDs internally and use the same SI codes in courses and later splits. Distinguish repeated visits from conflicting physical controls with the same code.
- Require explicit approval to disclose protected course information, even after unlocking. Preview the destination and the map itself. Do not send a password, original archive, unrelated credentials or private route geometry. Recheck the snapshot if a map or assignment changes after review.

**Exit** — Same race and choices produce the same proposed data on both platforms. A locked race, unresolved identity, missing position or unsafe mapping produces an actionable diagnostic before any upload.

### 4. Supply and verify the base map

Start with one externally prepared PNG or JPEG, map scale, world file and explicit coordinate reference system. Begin with a tested WGS84 UTM case. Allow paired WGS84 and pixel positions as an alternative after verifying axis direction and rotation. Use one georeferencing method per image. A world file alone does not specify the coordinate system.

- Reuse the [Course Designer map plan](course-designer-plan.md#jpg-and-png) and review the UTM math in [DesktopCourseOverlayExport](../desktopApp/src/main/kotlin/org/openardf/radiooracle/desktop/DesktopCourseOverlayExport.kt) before extracting shared transforms. Validate with independent checkpoints. Do not require the full editor.
- Show the exact image to be uploaded. Check the corners, center, start, finish, beacon and all selected stations. Test rotation, half-pixel origins, swapped axes, wrong zone or hemisphere, clipping and maps already carrying course overprints. Reject invalid transforms or off-map stations. Report checkpoint residuals in meters and agree on acceptable accuracy using a known map.
- Use [Livelox’s resolution guidance](https://www.livelox.com/Documentation/EventOrganisers/Maps?culture=en-US) as a reference for print scale and detail. A typical traditional map target is 0.75 pixels per ground meter. Preserve registration if resampling. Avoid a universal DPI rule.
- For an Eno-style geospatial PDF, prepare a clean raster and matching world file externally for the pilot. Treat direct GeoPDF ingestion, multiple maps, tested Condes KMZ import and vector overlays as extensions. Radio-Oracle’s existing route KMZ is not evidence of a compatible embedded base map.

**Exit** — The organizer can confirm the same alignment in Radio-Oracle and the Livelox preview. A misregistered test map fails locally or is visibly flagged before completion.

### 5. Implement organizer authorization

Use the system browser, OAuth2 authorization code flow, PKCE S256, a fresh state value and only `events.import`. Confirm a desktop loopback callback and Android redirect with Livelox before choosing the final URIs. Validate callback identity and state. Handle denial, timeout, a closed browser, token refresh, revocation and disconnect. No embedded API key.

Keep credentials in native protected storage on macOS, Windows and Android. Fall back to session-only access if secure storage is unavailable. Keep credentials, authorization URLs and private payloads out of settings exports, Race Files, Series archives, diagnostics and logs. Test switching organizers on the same computer.

**Exit** — An organizer can sign in and disconnect on each supported platform. A cancelled or stale callback cannot start a transfer. [OAuth reference](https://www.livelox.com/Documentation/Api/OAuth2)

### 6. Add direct event transfer and recovery

Use the [event integration API](https://www.livelox.com/Documentation/Api/EventIntegration). Keep these states visible to the organizer.

| Action | Expected behavior |
|---|---|
| Prepare | Validate the IOF file and all referenced names. Supply classes and map metadata in JSON. Use `courseDataFileNames` without duplicate inline controls or courses. Omit redundant connections if XML already assigns the classes. |
| Create upload | `POST /importableEvents`. Persist a unique, non-secret upload ID before sending when supported and reconcile with the returned ID. Recover the browser handoff from Livelox as needed. Keep this ID distinct from the final Livelox event ID. |
| Transfer files | `POST /importableEvents/{id}/files/{fileName}` for each referenced file. Stream large maps. Track progress and what needs retrying. |
| Validate | `GET /importableEvents/{id}/validationErrors`. Block errors. Show warnings with consequences and require review before proceeding. |
| Finish in browser | Open the returned `liveloxImportEventUrl`. The organizer chooses a new or existing event, checks access restrictions, class settings and publication time, then completes the import. |
| Confirm | `GET /importableEvents/{id}?includeImportedEvent=true` after return or on request. Show “Awaiting completion” until import is confirmed. Store the event reference and offer returned show and edit links in the proper contexts. Publication remains a separate condition. |

Persist only a minimal association between local race, organizer, importable ID, linked event and reviewed content fingerprint. On restart, retry or a copied Race File, verify the destination and offer explicit relinking or a new event. After a timeout, look up the proposed ID before another POST. If the outcome cannot be resolved, show “Upload status unknown” and require destination review before resubmitting. Limit retries and polling. Clean up an abandoned staging record only when safe and intentional. Never delete a linked event during cancellation or disconnect.

**Important update limit** — The documented external event PUT changes name and classes only. Verify re-importing revised maps and courses into an existing event before offering “Update map and courses.” Until verified, direct organizers to the Livelox administration page and explain any manual replacement steps.

**Exit** — An interrupted upload can be resumed or deliberately abandoned without duplicate events. The UI cannot confuse transfer, acceptance, import and public visibility.

### 7. Pilot, compare and release by capability

1. Run the ordered and radio cases with a disposable event and approved map. Confirm the viewer with two participant-authorized test routes using Livelox’s own tools. Check visibility before and after release from an independent viewer. Review the event window, class assignments, sequence, labels and map alignment.
2. Compare against the Windows findings. Record organizer steps, manual fixes, lost artwork, errors and ability to resume or update. Include a changed map and a changed class assignment. Keep artwork parity and safe updates as separate milestones.
3. Exercise packaged Windows and macOS builds and Android on a physical device. Include offline preparation, process restart, network loss, bad credentials, a large map and an organizer handoff. Linux is a best-effort desktop target under the current [project README](../README.md).
4. Rehearse an Eno-style event using a sanctioned copy and approved map. Never change the original. Write a short organizer guide with supported formats, limitations, manual fallback, privacy settings and recovery. Publish a capability matrix based on observed results.

**Release criterion** — A club organizer can prepare, validate, finish and reopen one correctly represented radio event without developer help, exposing no protected location before the intended time. If only ordered courses work, report that narrower outcome. Do not present it as demonstrated radio-O support.

### 8. Add timing and visual improvements independently

- **Results first where practical.** Offer a reviewed manual IOF ResultList for the [Livelox results upload](https://www.livelox.com/Documentation/EventOrganisers/Results?culture=en-US). Use SPORTident splits, class and participant matching. Confirm legitimate repeated visits, missed or extra stations, partial credit, DNS/DNF, off-course filtering, overnight finishes and corrected results. Review personal fields before transfer. Preserve official Radio-Oracle rankings.
- **Automate only with status feedback.** For a linked event, verify access to `POST /events/external/{id}/startLists` and `…/resultLists`. A returned operation ID means queued. The public documentation describes webhook feedback. Obtain a supported completion check for native clients before claiming automatic success. Do not require an inbound webhook server on the organizer’s device.
- **Artwork.** Test per-course SVG or PDF overlays without the base map. Compare positioned labels, bends, gaps, exclusions and corridors. Prevent duplicate symbols and inadvertent publication of a master map. Add multi-map support only after class-to-map selection is verified.
- **Convenience.** Add a verified viewer link to public results when the organizer elects to share it. Keep private administration links out. Leave GPS recording, route import, tracking and replay in Livelox. Any future individual route feature needs separate participant authorization.

## Engineering handoff

| Existing component | Reuse and edge cases |
|---|---|
| [EventModels](../shared/src/commonMain/kotlin/org/openardf/radiooracle/shared/event/EventModels.kt), [ResolvedCourseProjection](../shared/src/commonMain/kotlin/org/openardf/radiooracle/shared/event/ResolvedCourseProjection.kt), [EventAssignedControlOrder](../shared/src/commonMain/kotlin/org/openardf/radiooracle/shared/event/EventAssignedControlOrder.kt) | Resolve applied geometry, assignments and stable IDs once. The race has a local start and time limit, so request the missing zone and event end. Radio display order has no authority over visit order. |
| [IofXmlExports](../shared/src/commonMain/kotlin/org/openardf/radiooracle/shared/files/IofXmlExports.kt), [IofXmlValidator](../shared/src/commonMain/kotlin/org/openardf/radiooracle/shared/files/IofXmlValidator.kt), [IOF schema](../shared/src/commonMain/resources/iof/IOF.xsd) | Add explicit export options for selected categories and controls only, retaining the ordinary export defaults. Current output names courses by category, deduplicates definitions by SI code and uses one start and finish. Detect collisions and differing start or finish locations before export. Block unsupported layouts until modeled. |
| [DesktopProjectFiles](../desktopApp/src/main/kotlin/org/openardf/radiooracle/desktop/DesktopProjectFiles.kt), [Android IofXmlProcessor](../app/src/main/java/org/openardf/radiooracle/backend/files/processors/IofXmlProcessor.kt) | Desktop can pass protected geometry. Android’s existing exportCategories call omits it. Explicitly resolve authorized geometry for both paths and compare coordinates. Do not assume generic XML export includes all positions. |
| [PrescribedCourseGeometry](../shared/src/commonMain/kotlin/org/openardf/radiooracle/shared/event/PrescribedCourseGeometry.kt), [DesktopCourseGraphic](../desktopApp/src/main/kotlin/org/openardf/radiooracle/desktop/DesktopCourseGraphic.kt) | Reuse ordered visits, marker and line rendering where appropriate. Never use the route analyzer’s best order as an unordered course graphic. |
| [ResultExportPunches](../shared/src/commonMain/kotlin/org/openardf/radiooracle/shared/files/ResultExportPunches.kt), [PublicResultsPublicationRules](../shared/src/commonMain/kotlin/org/openardf/radiooracle/shared/publicresults/PublicResultsPublicationRules.kt) | Preserve the off-course export preference and publication review. The current XML split writer tracks successful codes in a set and normalizes times within one day. Characterize repeated visits and midnight crossing before timing integration. |

**Shared Kotlin** owns the export snapshot, coordinate math, payload and IOF options, warnings, transfer state, recovery logic, provider interfaces and tests. **Platform adapters** handle map selection and decoding, browser callbacks, credential storage, file streaming and native UI. Add comments where identity, visit order, time conversion, protected data and retry handling could be misread.

**Checks per implementation increment** — Inspect `just --list`, run focused tests, `just gradle :shared:desktopTest`, `just desktop-check`, `just android-check`, `just course-workflow-check` and `just iof-schema-check` with an independent reference schema. Add Android IOF and course workflow smoke checks where applicable. Include malformed XML, map transforms, token expiry, duplicate callbacks, timeouts after acceptance, 403/404, transient failures and restart tests. Compare the complete diff including new files, resolve unwaived warnings, and audit reuse, platform placement and non-obvious comments before review.

## Questions for Livelox

1. Is the existing client active with event-import access? Which callback URLs are approved for desktop and Android? Are variable loopback ports supported? Is there a test environment or a preferred disposable event procedure?
2. Does the importer honor IOF random-order groups separated by required controls? Can an app select Rogaining by class, restrict eligible controls per class, require the beacon before finish and retain meaningful labels? If the answer differs between viewer, splits and results, how?
3. How should a native app replace a map or course after import while preserving event identity, existing routes and class links? How should it recover when the first POST response is lost?
4. Are operation-status polling and list imports available to this client? What upload limits, file retention, request limits and map-coordinate conventions should we test?

The [public API conditions](https://www.livelox.com/Documentation/Api?culture=en-US) limit access to maps and tracks. Supply an organizer-authorized map and link users to Livelox for viewing. Do not design a dependency on downloading either asset through the API.
