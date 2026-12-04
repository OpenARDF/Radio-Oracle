# Radio-Oracle 1.0.55

## Point-to-point Orienteering

- Configure the Race File as Orienteering to keep the imported visit sequence through scoring, results and export. Each course numbers its visits from Start to Finish. Returning to the same SI station counts as a separate visit.
- Course maps draw every leg and omit the radio Beacon. Course editing and route optimization are disabled for Orienteering races.
- Desktop course reports and their PDFs label the prescribed sequence **Required control order**. Radio Orienteering reports retain **Ideal order** for the calculated sequence and use **Specified order** for a different supplied sequence or a retained Practice direction.
- When an imported SI number previously belonged to a fox, map it to the fox’s current SI number or import it as a separate station. Existing fox identities and course assignments survive either choice.

## Desktop distribution

The npm launcher bundles an updated archive library. The npm installation path requires Node.js 22 or later.

## Android release notes

Orienteering races now keep the imported control order through scoring and results. Visits are numbered per course, including repeat visits to a station. Course reimports preserve existing fox identities and assignments when an SI station number is reused.

## Standards review

IOF CourseData uses the standard `CourseControl.randomOrder` attribute for consecutive visits that may be completed in either order. ARDF JSON race and result exports carry the same instruction in an optional `random_order` field on a category control. Ordinary ordered courses omit it. The current upstream schema has no equivalent field. Publication requires a linked standards proposal under the [project’s compatibility policy](standards-compatibility-policy.md).
