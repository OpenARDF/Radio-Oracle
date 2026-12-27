# Late Import Operator Guide

Use this desktop guide when data changes after you have built the Race File. For the full setup sequence, see [From launch to results](race-day-workflow.md).

## Before Importing

Open **Setup → Race File → Settings → Readiness** and check **Race Readiness**. Empty categories can remain available for late entries. Check that each category with competitors has the correct course.

**Check for readouts first.** Once the race contains even one matched or unmatched readout, Radio-Oracle blocks control edits and control or course imports, including controls CSV. Preserve the recorded race and use a separate copy without readouts for a revised design. The three-second hold offered on some disabled menus cannot bypass these restrictions.

## Import Review

Check added, changed, skipped and affected-course counts before accepting an import. For late registrations, verify each new competitor's category and drawn start time before returning to Race Ops.

If the import appears to describe a different race type than the Race File, treat the warning as a stop-and-check prompt. Continue only when the imported file is truly intended for this race.

## Rollback

Check **Recent Import** on the Readiness page for the backup path. **Restore Before Import** restores the in-memory race as it was just before that import. This also undoes subsequent edits and readouts, so preserve the current race first. Choose **Save Race** to keep the restored version.

To recover later, use **Load Race File...** to open the listed `.rom.json` backup from Radio-Oracle's `import-backups` folder.

## Recalculate Results

After correcting data that affects scoring, choose **Results → Recalculate Results**. Check the standings and choose **Save Race**.

Recalculation re-evaluates stored readouts against the current course data, updates places, preserves status-only results such as DNS, and marks changed results unsent so they can be posted again.

## Automation Hooks

For regression checks and debugging:

```bash
./gradlew desktopApp:run --args="nav-availability /path/to/race.rom.json"
./gradlew desktopApp:run --args="recalculate-results --write /path/to/race.rom.json"
./gradlew desktopApp:run --args="readiness-summary --require-ready /path/to/race.rom.json"
```
