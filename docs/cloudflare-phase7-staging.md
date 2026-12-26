# Cloudflare results staging rehearsal

On December 25, 2026, the packaged macOS publisher and the Android app on an
API 37 emulator published synthetic results to the separate
[openardf-results-staging site](https://openardf-results-staging.pages.dev/).
The production project was left unchanged. Keep physical-device acceptance open.

## Test pages

| Orienteering | Radio orienteering |
| --- | --- |
| [Classic](https://openardf-results-staging.pages.dev/2026-07-27-orienteering-classic/) | [Classic](https://openardf-results-staging.pages.dev/2026-07-27-radio-o-classic/) |
| [Sprint](https://openardf-results-staging.pages.dev/2026-07-27-orienteering-sprint/) | [Foxoring](https://openardf-results-staging.pages.dev/2026-07-27-radio-o-foxoring/) |
| [Score-O](https://openardf-results-staging.pages.dev/2026-07-27-orienteering-score-o/) | [Sprint](https://openardf-results-staging.pages.dev/2026-07-27-radio-o-sprint/) |

The [series](https://openardf-results-staging.pages.dev/2026-07-27-six-event-formats-series/)
includes all six formats. The independent [mixed event](https://openardf-results-staging.pages.dev/2026-07-27-mixed-courses/)
uses the same stations for an ordered foot course and a free-order radio course.
Only the first has elevation samples. Heights in all these examples are synthetic.

## Publication sequence

Each publisher selected the staging project's main branch in retain mode.
Temporary test drivers called the packaged desktop classes and instrumented
Android app directly. They used the same export, remote synchronization,
upload, link and fresh download checks that the apps use. No operator changed
the saved destination to staging. Each row links to the individual deployment.

| Build and publisher | Operation | Files verified |
| --- | --- | ---: |
| 1.0.59g desktop | [Upcoming Classic and preliminary mixed event](https://5751ab65.openardf-results-staging.pages.dev/) | 27 |
| 1.0.59g Android | [Preliminary series](https://d0772359.openardf-results-staging.pages.dev/) | 128 |
| 1.0.59g desktop | [Official series with a deliberate spelling error](https://5e838b7b.openardf-results-staging.pages.dev/) | 134 |
| 1.0.59g Android | [Corrected series](https://36c18f7a.openardf-results-staging.pages.dev/) | 128 |
| 1.0.59h desktop | [Updated PDF handling and mixed event](https://4b6de09d.openardf-results-staging.pages.dev/) | 134 |
| 1.0.59h Android | [Corrected series and retained mixed event](https://7a4f5ae3.openardf-results-staging.pages.dev/) | 128 |
| 1.0.59i desktop | [Ideal routes on mixed and standalone Radio-O courses](https://6891aa3d.openardf-results-staging.pages.dev/) | 134 |
| 1.0.59j desktop | [Radio-O courses with mandatory bends](https://fbf622f2.openardf-results-staging.pages.dev/) | 134 |

Classic kept its public path from coming soon through the correction from
`Test00` to `Test0`. Both platforms rejected official eligibility for the
incomplete example. Desktop generates six additional analyzer PNGs for the
series. Android generates SVGs and preserved both desktop PNGs belonging to
the unrelated mixed event. All mixed-event files matched the preceding
desktop deployment byte for byte after the final Android update.

## Mandatory bends

The standalone radio examples use synthetic terrain. Every station is
at 110 m. Only the intermediate turns have higher elevations. A straight
shortcut would remove all climb. The desktop course calculator and the
published profiles agreed on the following measurements.

| Diagram and constrained leg | Direct course | With turns | Climb | Effective distance |
| --- | ---: | ---: | ---: | ---: |
| [Classic](https://openardf-results-staging.pages.dev/2026-07-27-radio-o-classic/course-graphics/course-category.svg) detour from Fox1 to Fox2 | 1,973 m | 2,213 m | 35 m | 2,563 m |
| [Foxoring](https://openardf-results-staging.pages.dev/2026-07-27-radio-o-foxoring/course-graphics/course-category.svg) two trail turns from 2 to 3 | 5,033 m | 5,497 m | 20 m | 5,697 m |
| [Sprint](https://openardf-results-staging.pages.dev/2026-07-27-radio-o-sprint/course-graphics/course-category.svg) fast-loop turn from 1F to 2F | 5,047 m | 5,136 m | 18 m | 5,316 m |

The direct column omits the turns for comparison. The profile uses
horizontal distance along the bent route. Effective distance adds 10 m
per meter climbed. The PNGs, course SVGs and matching runner legs kept
the turns without adding controls, labels or splits. The Sprint fast
loop remained dashed. The API 37 emulator reproduced all 29 SVGs and
passed the separate terrain-sampled Sprint and unordered Score-O checks.

## Results and limits

- A separate download from the stable host matched all 128 files after
  Android publication and all 134 after the desktop route update by SHA-256.
  Each event had six downloads. The seven PDFs used
  `application/pdf`. Each profile SVG, printable HTML and PDF displayed
  distance and elevation in meters. The mixed course without heights showed
  an unavailable notice. No synthetic private identifiers, transfer codes,
  or raw elevation fields appeared in the checked files. The
  [Phase 8 rehearsal](cloudflare-phase8-recovery.md) covers removals,
  historical publications and recovery.
- The [pinned IOF XML Results 1.3.0 renderer](https://github.com/mibanescu/iofxmlresults/tree/7028c19d9a91f0f1e193bda2c0e55768b6d54234)
  accepted all seven public documents with their IOF ResultLists. A local PHP
  harness used the plugin's own CSS and JavaScript without a WordPress theme.
  Chrome compared 36 standings rows and 240 splits across 390, 768 and
  1180 pixels. All 144 sampled style values matched. Touch, keyboard,
  filtering, expanded splits, leg comparison, script-free views and mixed
  label checks passed. The host site's theme can still change appearance.
- Cloudflare adds saved-route profiles, the downloads menu, route-order
  graphics and Sprint loop descriptions. The plugin's XML-only foot view
  can use given-name-first order, omit time behind and place net points last.
  The Cloudflare view uses the published name, computed time behind and net
  points first. Radio Sprint kept 1–5, Sp, 1F–5F and B.
- The [mixed Classic overview](https://openardf-results-staging.pages.dev/2026-07-27-mixed-courses/course-graphics/course-class1.svg)
  originally omitted its ideal route. After the fix, the downloaded SVGs
  matched the plugin route planner's supplied orders for mixed Classic
  (3 legs), standalone Classic (4), Foxoring (12) and Sprint (13). The
  six fast-loop legs in Sprint are dashed. The shared station reads
  **Sp, B**. The PNGs showed the same connections. Score-O had no route
  line. The plugin comparison used the saved orders from the fixtures.
  Coordinate-only estimates were tested separately in shared Kotlin.
  A local 1.0.59i export on the API 37 emulator reproduced all 29 SVGs
  byte for byte, including course overviews, runner diagrams and profiles.
- A desktop-generated QR image was decoded programmatically. The emulator
  received its contents privately and retrieved the encrypted payload over
  a forwarded local connection. Synthetic settings verified persistence,
  consent and single use. Live staging credentials were used in memory only
  on Android. Automated UI tests exercised cancellation, the removal warning,
  confirmation and the masked token summary.
- Before acceptance, repeat the [operator workflow](race-day-workflow.md)
  on a physical phone over a private LAN. Check camera scanning, device
  clocks, the Race Password prompt, cancellation and expiry. Use the actual
  menus to alternate the two publishers. Confirm the displayed link,
  retained events, course selection and a correction with the latest Race
  File. Do not use a production project for this test.
