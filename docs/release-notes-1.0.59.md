# Radio-Oracle 1.0.59

## Desktop Livelox import

- From **Export**, select **Preview Livelox Export** to review the georeferenced map and course before uploading. Courses must have a fixed visit order with unique station visits.
- Sign in through your browser, upload the reviewed files, and finish creating the event in Livelox. Verify **Publishing time** and **Searchability** before saving. Return to Radio-Oracle and select **Check import status** to recover the event link.
- If you change the map or course selection after staging an import, review and upload the revised files in the same dialog. Radio-Oracle re-enables the browser handoff after Livelox validates the new upload.
- Use Livelox for GPS replay and Radio-Oracle for official standings and splits.

## Desktop distribution

The jDeploy package and bundled launcher use updated dependencies.

## Android release notes

Radio-Oracle remembers whether to omit off-course punches from results. SPORTident station history erasure now verifies that the history is empty, records station activity, and refreshes battery readings.

## Standards review

The outcome is **not-applicable**. The Livelox import uses a dedicated IOF CourseData export profile and keeps the existing Race File and general-purpose interchange schemas.
