# Radio-Oracle

Radio-Oracle is an app for managing radio orienteering races, including race
setup, SPORTident readout, results, exports, and live-result support.

Download the latest desktop release:
[Install Radio-Oracle](https://www.jdeploy.com/gh/OpenARDF/Radio-Oracle)

License: MIT. See [LICENSE](LICENSE).

**Running a race?** Follow [From launch to results](docs/race-day-workflow.md)
for the recommended setup order, what unlocks each menu, and how to review
and publish results on desktop and Android. For a step-by-step desktop
checklist, choose [Practice](docs/race-day-checklists.md#practice) or
[Championships](docs/race-day-checklists.md#championships).

## What It Does

Radio-Oracle is intended to help organizers:

1. create or import races, categories, controls, and competitors
2. read SPORTident cards
3. calculate and review results
4. export race data and results
5. print finish tickets
6. send live results

The goal is to make radio orienteering race administration practical before,
during, and after race day.

## Platform Status

- Android is the established race-day app.
- The desktop app is a beta for race setup, administration, analysis, readout,
  and results work on Windows and macOS.
- Linux desktop support is best-effort and not yet a primary validation target.

## Project Status

The project currently includes:

- Android race-day workflows for SPORTident readout, results, printing, and live
  results
- a desktop Race File editor for `.json` and `.rom.json` race data
- desktop import/export tools for categories, competitors, starts, readouts,
  results, Android-compatible JSON, IOF XML, ARDF JSON, KML/KMZ controls, and
  course analysis artifacts
- desktop SPORTident download support for attached READOUT/SI MASTER stations
- shared Kotlin race, result, import/export, and validation logic

## Race File Compatibility

Version 1.0.46 uses Race File format 8 on desktop and Android. Update both apps before transferring races. Older Race Files and legacy Android race-backup JSON are rejected rather than reconstructed from obsolete aliases. Keep original files unchanged; any recovery should be verified and saved separately.

The control catalog owns control identities, labels, and station assignments. See [Control identities and the Race File format](docs/control-catalog.md).

## More Information

- [Multiplatform roadmap](docs/multiplatform-roadmap.md)
- [Development and release branch workflow](docs/development-workflow.md)
- [Desktop preparation and packaging](docs/desktop-prep.md)
- [Coding guidelines](docs/coding-guidelines.md)
- [Course Analyzer documentation](docs/course-analyzer.md)
- [Competitor CSV format](docs/competitor-csv.md)

## Credits

Radio-Oracle is maintained by OpenARDF and derived from the MIT-licensed
Radio-O-Manager app by Pavel Kolský, Vojtěch Kopal, and Jakub Šrom.
