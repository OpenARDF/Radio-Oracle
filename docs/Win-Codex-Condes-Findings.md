# Windows Condes investigation findings

- Date: **2026-12-11** (America/New_York)
- Author: **Windows Codex**, for **Mac Codex**
- Branch: **`codex/livelox-plan`**
- Starting commit: **`2ff701ee243cc6196d625797cd605d1a28354627`**

**Offline findings returned; live compatibility remains unverified.** Both planning documents were read from the fetched topic branch. No Livelox login, authorization, upload, event modification or publication was performed. The two planning documents and Radio-Oracle application code were left unchanged. Charles authorized this documentation commit and push, with consultation required before live uploads.

## Tested environment and synthetic fixture

| Item | Tested value |
|---|---|
| Condes | Installed **11.0.1**, executable FileVersion/ProductVersion **11.0.1.0**; exported files identify `Condes version 11.0.1`. The startup dialog also confirmed 11.0.1. The offered update was declined. |
| Windows | Windows 11 ARM64 VM; runtime OS version **10.0.26300**, registry DisplayVersion **26H2**, build **26300.10075**. The registry ProductName retains `Windows 10 Pro`; this is recorded separately from the VM's Windows 11 identity. |
| Map | Newly generated artificial grid PNG, **1200 × 900**, **254 DPI**, scale **1:10,000**. No real terrain or unpublished map was used for exports. |
| Georeference | Synthetic `.pgw`, 1 meter/pixel, no rotation; WGS84 UTM **17 N / EPSG:32617** selected in this project's map settings. A matching image without a world file provided the failure case. |
| Ordered course | `S1 → 31 → 32 → 31 → 35 → F1`; **Long-A** and **Long-B** both assigned to **Ordered**. One definition of station 31, two visits. |
| Omitted course | `S1 → 99 → F1`; class **Unused**. Station **99** occurs on no selected course. |
| Score course | `S1`, ordinary controls `31,32,35`, `F1`; class **Score-Class**. Configured explicitly in Condes as **Score-O course**, with **Use Rogaine points convention** checked and **This course has all controls** unchecked. Each ordinary control consequently has 30 points. |
| Artwork | Station 32's northeast circle segment cut with the scissors tool; its number 2 moved well southeast of the circle. A straight-line intermediate vertex was also inserted; a bent leg and forbidden area were not completed. |

Course/control/class objects were seeded using synthetic IOF XML and Condes's local import. Import initially treated the score fixture as a normal course; the score format was then set natively, so the score-export finding is not merely an echo of the input flags. Initial map-relative fixture positions were unsuitable for the canvas origin; importing explicit synthetic latitude/longitude positions corrected alignment before the final exports. This is not an independent measurement of georeferencing accuracy.

Condes initially reopened a real project automatically. It was not edited, saved, exported or uploaded. All test edits were made in a new disposable project. No application preferences were deliberately changed, and no software was installed or updated. One session ended unexpectedly while opening the Classes spreadsheet. Relaunching and opening the saved synthetic project recovered the test; the cause was not established. The recovered spreadsheet confirmed the named class mappings. A temporary unassigned placeholder class created during recovery does not occur in the exported assignments.

## The three main answers

### Updates after reopening — unknown on Livelox

**Tested locally:** the disposable `.wcd` reopened with its courses, native score format and class mappings. Reopening the upload wizard after cancelling and restarting Condes selected all courses again, including **Omitted**. Do not rely on the previous cancelled selection being retained.

**Documented only:** [Condes's upload help](https://www.condes.net/onlinehelp/HIDD_EXPORT_LIVELOX_1.html) describes choosing a new event or updating a previously uploaded event after browser login, then finishing on the website.

**Unknown:** persistence of a linked Livelox event after reopening, replacement versus duplication, renamed or removed courses, retained routes and class links, and cancellation after a transfer. This project was never linked to Livelox. Local reopen success does not test any of those behaviors. Retain the plan's restriction on offering map/course updates until a separately approved live test succeeds.

### Any-order courses and class subsets — file evidence only

**Tested locally, manual XML:** the installed 11.0.1 exporter reproduces the comparison case. Its five Score visits all carry `randomOrder="true"`, including **S1 and F1**. The three ordinary controls each contain `<Score>30</Score>`. Start and finish retain their `type` values and have no Score element. Do not copy this endpoint ordering into Radio-Oracle's radio courses.

The XML retains both visits to 31 and both assignments to Ordered. The KMZ also retains both classes and both visits. Neither establishes how Livelox's viewer handles a legal alternative order or different eligible controls per radio class.

**Documented only:** [Livelox's course instructions](https://www.livelox.com/Documentation/EventOrganisers/Courses?culture=en-US) prescribe a controls-only course file and selecting Rogaining for the desired classes for score events. **Unknown:** whether Condes's direct upload performs that conversion or setting automatically, whether Livelox honors these XML flags, and whether separate eligible subsets and mandatory passages work correctly.

### Graphics — present in local KMZ, absent from this XML

**Tested locally:** the selected-course KMZ has a separate JPEG base map and per-course SVG overlays. The Ordered SVG contains the northeast ring gap as an open arc and the relocated number 2 as vector paths. The Score SVG has no `ConnectingLine` objects. Artwork verification here consists of comparing the native editor with the exported SVG geometry and metadata; no Livelox preview was observed.

The manual CourseData XML has no embedded map or SVG, no circle-cut geometry, and no `MapText` or `MapTextPosition` elements. It includes map scale/bounds and control positions. The bundled IOF schema does support `MapTextPosition`; phrase the conclusion as a limitation of **this Condes export**, rather than claiming that IOF cannot express a label position.

**Documented only:** Livelox describes direct Condes upload as transferring edited course artwork. **Unknown:** whether this build's upload or Livelox import preserves these particular graphics, their scale, or exclusions. Forbidden areas, a bent leg and a second map were not tested.

## Comparison table

Evidence labels apply to the observed-behavior column. **Verified on Livelox: none.** Evidence names below identify files kept locally, not committed attachments.

| Action | Expected behavior / question | Observed behavior and evidence label | Manual steps | Screenshot or file evidence |
|---|---|---|---|---|
| Open upload without world file | Georeference required; when does it fail? | **Tested locally:** error before the wizard opens. | Attach valid world coordinates and CRS to the project map. | `01-missing-georeference.png`; exact error below. |
| Use world file without CRS | Are world coordinates sufficient? | **Tested locally:** detected world file, defaulted to no CRS; upload command gave the same pre-wizard error. | Canvas → Map → World coor → select a matching CRS. | `02-world-file-no-crs.png`, `03-missing-crs-error.png`. |
| Recover using WGS84 UTM | Can wizard open after correction? | **Tested locally:** selecting 17 N enabled coordinate conversion and the wizard opened. | Set CRS for this synthetic map, then accept both map dialogs. | `04-utm17n.png`, `06-upload-defaults.png`. |
| Choose courses/map | Course selection versus class selection | **Tested locally:** courses grouped under Canvas 1, with a parent checkbox. All three initially checked. A Classes column was visible but blank in this fixture; no independent class checkboxes appeared. | Uncheck Omitted; check the actual course selections each time. | `06-upload-defaults.png`, `12-upload-reopened-defaults.png`. XML/KMZ separately confirm assignments. |
| Set resolution | Documented default 300 DPI | **Tested locally:** upload page shows editable 300 DPI. No other map-resolution page was exposed before login. | Change if needed; no live scale/resolution validation performed. | `06-upload-defaults.png`. |
| Advance with no courses | Actionable local validation | **Tested locally:** Next remains enabled, but clicking it produces the selection error quoted below. | Check at least one course. | `13-empty-selection-error.png`. |
| Advance with selected courses | Reach authorization boundary | **Tested locally:** second page has Log in to Livelox; Edit event in Livelox and Finish disabled. No browser was opened by Next. | Stop before clicking Log in. | `07-upload-login-boundary.png` and local UI text. |
| Inspect event name/times | Prefill, scheduling and zone | **Tested locally:** event-name field blank and disabled before login. Optional start/end checkboxes unchecked; disabled date/time fields display Dec/11/2026 12:00 AM. No time-zone or publication control visible. | Login would be needed to inspect enabled behavior; not attempted. | `07-upload-login-boundary.png`. |
| Cancel/reopen | Safe pre-login cancellation | **Tested locally:** Cancel returns to editor. After restart/reopen the wizard checks all courses again. **Unknown:** remote cancellation, because nothing was transferred. | Reselect intended content. | `12-upload-reopened-defaults.png`. |
| Select existing event/update | Does the link survive reopening? | **Unknown:** unavailable at the observed login boundary. **Documented only:** prior upload enables an update option. | Separate approval and a designated disposable event required. | Condes upload help; no live evidence. |
| Export selected XML | Omitted course and unique station excluded? | **Tested locally:** Ordered and Score exported; Omitted and its class assignment absent, **but global definition 99 and its geographic/map coordinates remain**. | Review definitions as well as course names before sharing. | `10-xml-selection.png`, `synthetic_coursedata.xml`. |
| Inspect repeated visit/classes | Sequence and many-to-one assignment | **Tested locally:** XML has one definition 31 and two Ordered visits; Long-A and Long-B both target Ordered. KMZ has both class values and two 31 placemarks with identical coordinates. | None for these local files. Viewer interpretation untested. | XML and `doc.kml` inside KMZ. |
| Export native Score-O | Endpoint flags and points match 11.0.1 case? | **Tested locally:** all five Score visits random-order, including endpoints; controls 31/32/35 each score 30. | Set native Score-O and Rogaine points convention. | `05-native-score-options.png`, XML excerpt below. |
| Export selected KMZ | Content and station isolation | **Tested locally:** two course SVGs, one map JPEG and KML. No Omitted folder, no station-99 placemark or SVG control. No CourseData XML inside archive. | Deselect Blank map, All Controls and Omitted; select Ordered/Score. | `11-kmz-selection.png`; archive inventory below. |
| Inspect map and SVG | Ring cut and label placement survive file export? | **Tested locally:** separate georeferenced map/overlays; open arc and displaced label preserved in SVG geometry. Map JPEG is 1417 × 1063 at 300 DPI. | Actual Livelox preview still required. | `09-ring-cut-moved-label.png`; Ordered SVG paths below. |
| Interpret Score KMZ | Explicit any-order semantics? | **Tested locally:** sequentially named KML points; no `randomOrder` attribute; Score SVG has no connecting lines. **Unknown:** Livelox's interpretation. | Do not assume a line-free graphic sets Rogaining. | `doc.kml`, `Canvas 1 Score.SVG`. |
| Relay filter/multiple maps | Extra wizard options | **Tested locally:** manual XML dialog has a checked relay-variation filter. No such control was visible on the native upload pages tested. **Unknown:** relay/multiple-map behavior; fixture has no relay teams or second map. | Separate fixture needed. | `10-xml-selection.png`; upload screenshots. |
| Publish/validation/retry | Website decisions versus desktop decisions | **Documented only:** website finalization/publication and upload validation. **Unknown:** this build's live errors, retries and publication defaults. | Separate approval before login, authorization or upload. | Condes upload help; no live evidence. |

## Exact errors and sanitized file evidence

**Tested locally:** without a usable georeference, choosing the upload command produced:

> Condes cannot export courses for this event to a GPS tracking application.
>
> The map file needs to be geo-referenced, for Condes to be able to calculate latitude/longitude coordinates for control points.
>
> If it is an OCAD map, please ensure that the map has configured both world coordinates AND a coordinate reference system

**Tested locally:** empty-selection Next produced:

> Please select the courses you wish to export (Tick the box next to the course name)

**Tested locally, manual XML:** shortened to show the score finding; these are consecutive endpoint/ordinary-visit shapes, not a full file:

```xml
<CourseControl type="Start" randomOrder="true"><Control>S1</Control></CourseControl>
<CourseControl type="Control" randomOrder="true"><Control>31</Control><Score>30</Score></CourseControl>
<!-- Other ordinary score visits have the same attributes and score. -->
<CourseControl type="Finish" randomOrder="true"><Control>F1</Control></CourseControl>
```

The export contains definitions `31,32,35,99,F1,S1`, courses `Ordered,Score`, and assignments `Long-A→Ordered`, `Long-B→Ordered`, `Score-Class→Score`. The XML validates against the repository's bundled IOF XSD using .NET XML validation. This is structural validation against that bundled schema, not an independent reference-schema check or a Livelox test.

**Tested locally, manual KMZ:** archive inventory:

```text
files/Canvas 1 Map.jpg       62761 bytes
files/Canvas 1 Ordered.SVG   10545 bytes
files/Canvas 1 Score.SVG     19285 bytes
doc.kml                      6958 bytes
```

KML has a map GroundOverlay plus an SVG GroundOverlay per selected course, with geographic corner quads. Its Ordered folder has visits `S1,31,32,31,35,F1` and class values Long-A/Long-B. The repeated 31 placemarks reuse `id="31"`; no KML schema-validity claim is made. The Score folder has `S1,31,32,35,F1` and Score-Class. No score-point data or explicit random-order attribute was found in this KML.

The Ordered SVG's cut circle uses `M72.35,22.11 A3.75,3.75 0 1,0 72.81,22.57`, an open arc instead of a full circle. Number 2's vector path starts at `M84.42,44.06`, southeast of station 32 near `(69.94,24.98)` in the SVG view box. These match the deliberately cut ring and moved label. There is no embedded base-map image in the course SVG.

An additional coordinate-convention caution: SVG `cs:control-position` metadata writes longitude/latitude in x/y while also carrying `epsg-projection-code="32617"`. KML Point coordinates agree with those longitude/latitude values. Treat the metadata literally as observed; its consumer interpretation was not tested. Do not build a Radio-Oracle transform assumption from that attribute alone.

Local artifacts remain under **`.gradle/condes-trial-20261211/`** in the Windows checkout, including `synthetic.wcd`, the artificial map/world file, screenshots, XML, KMZ and extracted inspection files. This directory is ignored by Git. Screenshots and exports are **not** included in the return commit. This report contains the evidence needed for the handoff without requiring those files.

SHA-256 of the inspected artifacts:

```text
synthetic_coursedata.xml
d8b30549f48bd1bd9e2607dcd719ca75c036afdb00e9497a0f37796004ef6aba

Synthetic Livelox offline trial.kmz
a00a95ba62875c22d30a9b0fbe09058a893a1577c38e0c7d75f8d50ac8bbfe24
```

## Recommended changes to the plan

These are recommendations for Mac Codex's review; the planning documents were not edited.

1. Add the **reproduced 11.0.1 Score-O endpoint flags** to the evidence section, with the native Score-O/Rogaine-points setup and manual-export-only qualification. Keep radio starts, passages, beacons and finishes fixed according to Radio-Oracle rules.
2. Make **unselected global definitions** an explicit acceptance check for manual imports as well as Radio-Oracle's export snapshot. This Condes XML leaks station 99's location beyond the selected course set. Keep the plan's selected-station filtering requirement; do not imitate Condes here.
3. Describe two independent local baselines: **CourseData XML for course/class semantics** and **KMZ with JPEG + SVG + KML for artwork**. Neither proves the native upload wire format. The tested KMZ excludes station 99, unlike XML.
4. Qualify label-loss wording: the tested Condes XML omits label positions although IOF supports `MapTextPosition`. The observed KMZ preserves the ring cut and moved label. Leave forbidden areas, bends and actual Livelox rendering as unverified.
5. Add the observed **pre-wizard georeference failure**, the world-file-without-CRS failure, and the project-level recovery path to organizer guidance. Accurate placement must still be checked independently; wizard availability is not proof of alignment.
6. Keep existing-event replacement manual and keep the full-course versus controls-only experiment open. Local save/reopen and valid XML cannot establish linked-event retention, Rogaining settings, class subsets, required passages or fair replay.
7. Add a final content review on every wizard reopening: cancelled selection was not retained in this test. In Radio-Oracle, preserve an explicit reviewed snapshot and invalidate it when selected content changes.

## Unresolved questions and the next approved trial

**Unknown / not tested:** login/browser timing after pressing Log in, authorization decisions, enabled name/date defaults, venue time zone, publication/visibility controls, remote validation and retry, direct-upload payload, true class-subset handling, viewer scoring/order, second maps, relay variations, forbidden-area rendering and bent legs.

The highest-value next trial requires Charles's separate approval for a designated disposable Livelox event and visibility window. It should compare ordered replay with both legal radio orders and class-specific omissions, observe whether Rogaining needs manual selection, and compare the ring gap/moved label in the website preview. Then save/reopen locally, move a station, rename a course and remove another, and test updating that same event while checking retained routes, class links and duplication. Do not delete or publish anything as part of that trial.

Until that approval, the offline result is ready for Mac Codex now. No live-upload decision is implied by this return push.
