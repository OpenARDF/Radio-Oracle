# Cloudflare field acceptance rehearsal

**December 26, 2026.** The software rehearsal passed on macOS and the
Android emulator. Physical readout, paper tickets and operator sign-off
remain open before [Phase 10](multiplatform-roadmap.md#cloudflare-results-display).
The [seven-race series](https://phase9-field.openardf-results-staging.pages.dev/2026-07-27-field-acceptance-series/)
uses synthetic competitors, punches and terrain on the staging project's
`phase9-field` preview branch. Production and the default staging site
were unchanged.

## Cases to repeat

| Race | Observed result |
| --- | --- |
| [Orienteering Classic](https://phase9-field.openardf-results-staging.pages.dev/2026-07-27-orienteering-classic/) | The route 31, 32, 31 counted both prescribed visits to 31 separately. |
| [Orienteering Sprint A](https://phase9-field.openardf-results-staging.pages.dev/2026-07-27-orienteering-sprint-a/) and [Sprint B](https://phase9-field.openardf-results-staging.pages.dev/2026-07-27-orienteering-sprint-b/) | The same runner and card completed 31, 32, 33 and 33, 32, 31 in 9:10 each. Each race retained its own result and link. |
| [Orienteering Score-O](https://phase9-field.openardf-results-staging.pages.dev/2026-07-27-orienteering-score-o/) | In 32, 32, 90, 31 the repeated 32 and unassigned 90 earned nothing. At 11:01 the runner earned 60 of 70 points in the 10-minute class and 70 in the 20-minute class. |
| [Radio-O Classic](https://phase9-field.openardf-results-staging.pages.dev/2026-07-27-radio-o-classic/) | Fox1, Fox2, B scored two foxes. The detour gave 2,213 m and 35 m climb. |
| [Radio-O Foxoring](https://phase9-field.openardf-results-staging.pages.dev/2026-07-27-radio-o-foxoring/) | Pine, Oak, Creek, 4, 5, 1F through 5F, B scored ten foxes. The trail turns gave 5,497 m and 20 m climb. |
| [Radio-O Sprint](https://phase9-field.openardf-results-staging.pages.dev/2026-07-27-radio-o-sprint/) | An early 1F on the wrong loop earned no credit or leg place. The subsequent 1 through 5, Sp, 1F through 5F, B scored ten foxes. Station 99 served both Sp and B. The route measured 5,136 m with 18 m climb. |

For the correction, bib 101 initially lost five points per started minute
overtime and placed third in Score 10. Correcting the elapsed time from
11:01 to 10:00 removed both penalties. All three runners shared first at
70 points despite times of 8:55, 9:40 and 10:00. Score 20 was unchanged.

## Readout, printing and publication

The packaged desktop app ran on Apple silicon, macOS 27.2.1 and Temurin 17.
The Android debug app ran on the Small Phone API 37 emulator with 16 KB
pages and a 720 × 1280 display. Final comparisons used test build
1.0.60f on both platforms, Android version code 68.

Temporary test drivers passed ten synthetic SI-Card8 memory images through
the shared SPORTident parser and the apps' readout and correction paths.
Android stored the results in Room. Four Score-O tickets before the edit
and all ten tickets after it agreed across platforms for order, labels,
status and times with matching clock settings. The comparisons ignored
blank lines and capitalization of the run time heading. Desktop produced
32-column ESC/POS output. Android formatted the tickets and correctly
requested printer setup. No physical printer was connected.

The Android Results screen showed the official Sprint result with ten
foxes in 9:10. Publishing was disabled without settings. The drivers used
the apps' publishing services and a temporary encrypted settings transfer
for the following uploads. They left no saved staging credential on Android.
The operator still needs to exercise the complete menus on hardware.

| Test build | Preview deployment | Files verified |
| --- | --- | ---: |
| Desktop 1.0.60d | [Official series before the correction](https://7afbdd23.openardf-results-staging.pages.dev/) | 128 |
| Android 1.0.60d | [Corrected Score-O](https://996512ba.openardf-results-staging.pages.dev/) | 121 |
| Android 1.0.60e | [Corrected IOF creator](https://9dcc8510.openardf-results-staging.pages.dev/) | 121 |
| Android 1.0.60f | [Complete PDF routes](https://302ed13a.openardf-results-staging.pages.dev/) | 121 |

Fresh downloads matched the initial and final manifests by SHA-256. The
last two updates left the corrected standings unchanged in every class.
All 24 final SVGs matched the desktop export byte for byte, including the
bent course lines, elevation profiles and runner diagrams. Android omitted
seven desktop analyzer PNGs and used new filenames for 14 course and
profile SVGs after import. All 21 retired paths returned the new home
page via the Pages HTTP 200 fallback. Check the content as well as the
status code when repeating this test. During one update four paths needed
a repeat check while the preview changed. No synthetic card numbers,
private route markers or publishing credentials were found in the public files.

## Display and downloads

The reference was IOF XML Results WP Plugin 1.3.0 at
`7028c19d9a91f0f1e193bda2c0e55768b6d54234`, with the published XML and
matching radio course definitions so the plugin could identify the loops.
At 390, 768 and 1,180 pixels, 30 standings rows and 186 split comparisons
agreed on competitors, places, times and leg order after accounting for
clock formatting and spectator and beacon labels. Checks covered keyboard
and touch expansion, directional filters, Score-O comparisons, images,
page width and access with scripting disabled. Android WebView opened
the series and each race, counted the links and expanded the first result.

Cloudflare shows the Score-O breakdown and inline loop status. An extra
wrong-loop visit appears as **Wrong loop** on the site, **?** on the
ticket and **AP** in split reports. Tickets with aliases enabled and
human-readable splits use **Sp** and **B**. Machine exports preserve
station numbers and the legacy JSON can still contain the source alias
`M`.

All 42 race downloads were checked against the results, including printable
HTML, PDF, CSV, IOF XML and final and live JSON. The 62 CSV split rows
agreed after treating 10:00 and 10:00:00 as the same start. The
[Sprint PDF](https://phase9-field.openardf-results-staging.pages.dev/2026-07-27-radio-o-sprint/downloads/split-results.pdf)
and [Foxoring PDF](https://phase9-field.openardf-results-staging.pages.dev/2026-07-27-radio-o-foxoring/downloads/split-results.pdf)
now print the complete long punch order through B beneath the summary.
The public IOF creator includes the Radio-Oracle build on both platforms.

## Verification record

The shared, desktop and Android host suites passed 3,471 tests with nine
conditional skips. The separate desktop to Room round trip passed all
three steps. Android lint reported zero errors and 25 existing dependency
or tool update notices. The Cloudflare reference check passed.

On the emulator, 13 repository tests and three temporary tests covering
readout, staging publication and the live preview in WebView passed. The
headless emulator logged `bad color buffer handle` on both boots, including
one with Vulkan disabled. All 15 non-publishing tests passed again on that
boot. The race list rendered correctly and both Android crash logs were
empty. Treat this as a headless display diagnostic for this run only.
Check the physical display during field acceptance.

## Physical field checklist

Use the [race-day workflow](race-day-workflow.md) and a separate staging
preview. Keep real personal information, card numbers and credentials out
of the public examples and the acceptance record.

- [ ] Record app builds, operating systems, phone model, SPORTident reader,
      card types, printer models, connection types, date and operators.
- [ ] Transfer staging settings by QR code to a physical phone. Check the
      password, cancellation, backgrounding, successful import and rejection
      of a reused transfer. Confirm the destination on both screens.
- [ ] Read physical cards on desktop and Android USB OTG for all six cases
      above. Verify the selected race before each Sprint readout. Repeat the
      Score-O correction and confirm both the tie and unchanged longer class.
- [ ] Print and reprint after editing via the desktop system or USB printer
      and Android Bluetooth printer. Check the 58 mm, 32-column paper for
      clipping, visit order, wrong-loop status, Sp/B, names and times.
- [ ] Have operators publish from the desktop menus and correct from the
      phone. Open the saved links on a separate device. Compare tickets,
      standings, diagrams, profiles and all six downloads per race. Check
      for private values and obsolete files using [the recovery procedure](cloudflare-phase8-recovery.md).
- [ ] Record the preview URLs, deployment IDs, verified file hashes,
      discrepancies, retest results and operator sign-off. Close Phase 9
      only after resolving discrepancies, before the supervised rollout.
