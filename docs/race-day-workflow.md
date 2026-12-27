# Radio-Oracle from launch to results

For a scheduled race, work in this order on desktop.

**Race File → Courses and controls → Categories → Competitors → Start List → Race Ops → Results**

Although Setup lists **Competitors** above **Categories**, set up categories
first. You need at least one category to open Competitors and a valid category
for every entrant to draw starts. If you load a prepared file, resume at the
first missing step.

> **Before the first readout, save and duplicate the Race File.** Even one
> unmatched readout enables Results and locks control editing and course
> imports immediately. Run rehearsals and **Insert Test SI Downloads** only
> in a separate copy.

For a drop-in session, see [Practice](#practice). For phone or tablet operation,
see [Android](#android).

## How the desktop menus work

Use the bottom buttons **Setup**, **Race Ops** and **Results** to change
workflows. On the left, a `>` opens a page or submenu. Other choices run a
command or open a dialog. If the other choices disappear, use **< Back** or
a breadcrumb above the work area to return. Selecting a bottom button again
returns to that workflow's home. Results opens directly on the standings.

### Why a button is gray

| Desktop destination | What makes it available |
| --- | --- |
| **Setup → Race File** and **Setup → More...** | Always available. Use **Race File → Settings** for preferences or **More... → SPORTident** for station and card tools. |
| **Setup → Courses** | A Race File is open. |
| **Setup → Categories** | The open race has at least one control. |
| **Setup → Competitors** | The race has at least one control and one category. |
| **Setup → Start List** | The race has controls, categories and at least one competitor. Every competitor belongs to an existing category. |
| **Race Ops** | All Start List requirements are met and every competitor has a drawn start time. Practice only needs an open Race File. |
| **Results** | The race contains at least one readout, matched or unmatched. A status-only entry such as DNS also counts. Results can be available while Race Ops is gray. |

Hover over a gray button for the reason. The status bar reports the first
missing Race Ops or Results requirement. If the tooltip offers it, hold the
button for three seconds to explore. The warning background means the
requirement still applies. You cannot long-press a disabled command,
**Courses → Controls** or **Courses → Import** to override its restrictions.

**Save Race** is at the bottom of the left menu. An asterisk in the status bar
marks unsaved changes. Save Race is gray when no race is open or the saved file
is already up to date.

## 1. Set up the Race File

First launch opens **New Race or Series**. On return, **Welcome Back** offers
**Open Last**, **Open Other...** or **Start New** if the last file is available.
From **Setup → Race File**, use **Load Race File...** or **New Race or Series...**.

> **Check the race details against the event bulletin before you build courses
> or draw starts.** The wizard defaults to **Classic 80m**, **Practice** and
> **120 minutes**. A race named "National Sprint" can still score as Classic and
> accept unknown cards as new competitors if you leave those settings in place.

Use one Race File for each race. Categories usually share the race format,
band and time limit. **Orienteering** allows a separate foot format per
category and a separate duration for each Score-O course. For an existing file,
open **Setup → Race File → Edit Race Details**. The two selectors immediately
before the time limit are format first and type second.

### Check every field

| Wizard field | What to enter and why |
| --- | --- |
| **Race name** | Use a distinctive name such as **Pine Ridge Saturday Sprint**. The wizard suggests a filename from the name. Check **Race File Name** separately when reopening a file. |
| **Competition format** | Choose the [format and band](#choose-the-competition-format) that match the controls on the course. This sets how Radio-Oracle scores punches. |
| **Competition type** | Choose the [event level](#choose-the-competition-type). It controls start list requirements, how unknown cards are handled and which awards are available. |
| **Time limit (minutes)** | Enter the published allowance for each runner in whole minutes. With a limit of 120, exactly 2 hours is within the limit. One second more gives **Over time limit**. A value of 0 gives no time allowance. Score-O uses the category duration and deductions below. |
| **Race Start Date/Time** | Enter the local race date and the start time the crew will use as zero for the draw. Confirm both on race day. Race Ops, **In Forest**, result timestamps and exports depend on them. |

**Why the start matters.** Unless a Score-O mass start is selected,
Radio-Oracle uses the SI start punch when present.
Without one, it adds the drawn delay to the race start. A `12:00` delay
from 09:00 gives a 09:12 start. A 10:12 finish means 60 minutes on course.
Entering 09:05 by mistake shifts that start to 09:17 and reports 55 minutes.

### Import, review and save

If using **Import IOF 3.0 CourseData...**, do it first. It replaces the
wizard's race list. Use **Next Race** to review each imported race. The wizard
sets all of them to Classic 80m and 120 minutes. Verify the suggested date,
time and level. Local maps to District. Club, missing or unrecognized
classifications map to Practice.

For separate races, such as Classic 80m and Classic 2m, use **Add Another
Race**. It suggests the next day and restores the defaults for the new race.
Choose **Finished Adding Races**, name the [series](event-series.md) if
prompted, then verify every race in **Review New Competition**. Choose
**Create** to save one race as `.json` or a whole series as `.roseries`.

If registrations arrive first, **Race File → Import EventReg Website...** or
**Import Google Sheet...** can create Race Files. Review the same fields in
each one. Use **Competitors → Import** to update an existing roster.
For a club using the registration plugin, follow the
[WordPress import guide](wordpress-registration.md) to review and approve
additions to one race or a series.

### Choose the competition type

**Is this a drop-in session or a scheduled race?** For a drop-in Sprint,
choose **Sprint** and **Practice**. For a national championship on the same
course, choose **Sprint** and **National**. The scoring rules stay the same.
The start list, card handling and awards change.

| Competition type | What changes for the operator |
| --- | --- |
| **Practice** | Opening a Race File enables **Race Ops**. You can use custom Open categories. A download can create a competitor and infer a category from the punches. New punches or times on the same card can record another run. Identical downloads count only once. Championship awards are hidden. |
| **District** | Use for a scheduled local or district race. The normal start and card checks apply. There are no championship eligibility columns by default. |
| **Regional** | Check the **Reg.** column in **Competitors**. **Awards Results** shows Regional awards. National eligibility also qualifies a finisher for Regional awards. |
| **National** | Check **Nat'l** in **Competitors** for each eligible entrant. Only those finishers appear in the National standings under **Awards Results**. Review the time limit and draw settings below. |
| **International** | Use for an international race. The scheduled race checks apply. This choice alone enables neither National nor Regional awards. |
| **Other** | Use for a scheduled race outside the named levels. It requires a draw and handles unknown cards like District. It has no championship awards by default. |

**All five scheduled levels** require controls, categories and a roster.
Assign every entrant a valid category and start time to enable desktop Race Ops.
An unknown card stays unmatched until you assign it. Each competitor gets
one result. Standings carry a preliminary notice pending organizer review.

> **Leave a scheduled race at its proper level if Race Ops is gray.** Check
> the missing requirement on the status bar. Switching to Practice could
> turn a mistyped SI number into a second competitor at the finish.

#### Check the limit, draw and awards

In the **new race wizard**, selecting National leaves the entered time limit
alone. In **Edit Race Details**, selecting National fills in **180 minutes**.
Check the limit again whenever you change levels. If **Reset Start List
Settings?** appears, **Reset** selects **Ignore clubs**, **2 per time** and
**No start groups**. Choose **Keep Current** to retain your settings.
Neither choice generates a start list.

For a combined championship, open **Setup → Race File → Settings → App
Settings**. Under **Race awards**, select **Regional and National event
together**. This shows both eligibility columns for a non-Practice race.
Check each entry against the registration records. An overall place alone
does not establish award eligibility.

### Choose the competition format

For radio events, **Race Validator** checks these counts across the whole race. Each category
can use a subset of the foxes. In Practice, category fox counts are advisory.

| Competition format | Controls and scoring |
| --- | --- |
| **Orienteering** | Use this for foot Classic, foot Sprint and Score-O. Set each category's format after importing the courses. |
| **Classic 80m** and **Classic 2m** | Select the band in use. Both expect 5 foxes, 1 finish beacon and no spectator. Each assigned fox scores once in any order. |
| **Sprint** | Expect 10 foxes, 1 beacon and at most 1 spectator. The spectator (**S**) separates the loops. Without S, the beacon (**B**) marks the transition. Only slow foxes before the transition and fast foxes after it score. A runner needs the transition and at least one scoring fox on each loop to avoid **Did not finish**. |
| **Foxoring** | Expect 4 to 12 foxes, 1 finish beacon and no spectator. Assigned foxes score once in any order, as in Classic. Desktop records the band as **Combined**. |

For **Classic** and **Foxoring**, a runner needs a scoring fox and the
required beacon as the last control punch. A beacon alone or a missing
beacon gives **Did not finish**. For **Sprint**, check slow and fast fox
labels. A fast fox punched only before S earns no point. If B separates the
loops, the scorer does not require a second B after the fast loop.

**Existing files** can also show **Legacy Short**, scored like Classic.
For foot Classic and Sprint, check the imported order, repeat visits and
any sections marked for visits in any order. Missing a required visit gives
**Mispunched**. The separate **Sprint** race choice is for radio Sprint.

> **Changing the format does not rebuild courses.** Recheck the start,
> controls, courses and draw. At **Race Definition Changed**, choose **Save
> As New Race File...** to keep the original or **Overwrite Current File**
> to replace it. A copy retains existing readouts.

## 2. Prepare courses and categories

1. In **Setup → Courses**, check what the wizard or file already supplied.
   Use **Import** for IOF CourseData XML, KML/KMZ, GPX or a controls CSV.
   Review the proposed changes and accept or apply the import. For manual
   radio-orienteering setup, use **Controls** to enter the control labels,
   roles and SI station codes. Verify the codes against the stations in use.
2. Check **Unassigned courses**. Use **Assign to categories…** to create a
   category or give the same course to several categories. Under **Setup →
   Categories**, add or import any missing categories and verify each active
   category's assigned controls. Use **Pick** for manual assignments or
   **Assign Existing Course…** to reuse a course.
   For point-to-point Orienteering, import the prescribed visit order.
   Manual course editing is disabled for that format.
3. **Courses → Course Tools → Course Analyzer** is optional. Apply any changes
   you want to keep or discard the draft before assigning or deleting courses.
   Unlock protected course data with the Race Password when prompted.
   **Save Race** after checking the [applied courses](control-catalog.md).

Use **Race/Series** to check each race. A **Missing** race cannot open.
Before issuing starts, select **Series** to review **Competitor Matching**,
**Start Fairness** and **Series Validation**.

### Set up foot courses and Score-O

Choose **Orienteering** and import the IOF CourseData with numeric station
codes. On desktop, open **Setup → Categories → Course format and scoring…**
and select the category. On Android, open **Categories** and edit the category.
Keep Sprint A and Sprint B separate when the same runner can enter both.

For **Orienteering Score-O**, review the imported values or enter one
nonnegative whole number per assigned station, such as `31=10 32=20 33=0`.
Supply a positive limit in minutes or `mm:ss`. Enter the deduction in points
and the interval in seconds. Use a zero deduction when there is no penalty.

- Each station scores once, in any order. Repeats and unassigned punches
  remain visible. Neither earns extra points.
- A deduction applies for each started interval, down to a net score of zero.
  With a 30-minute limit and five points per 60 seconds, 30:00 costs nothing,
  30:01 costs five points and 31:01 costs ten.
- Select the mass start only when the event start applies to everyone on
  that course. Confirm the race clock. Choose whether a faster elapsed time
  breaks equal net scores. Check a test readout for each duration.
- Save changes. After revising local scoring on desktop, run **Results →
  Recalculate Results**. Android recalculates when saving the category.
  Check scores, tickets and standings before republishing.

For results scored elsewhere, load the matching courses and registrations
before importing an IOF ResultList on desktop. Check the class matches in
the preview and verify the places and totals in the resulting standings. The original
places and scores on imported foot results survive recalculation. Correct
them in the source and reimport. Missing fields stay blank. Only a recognized
SI-Droid Score and Penalty pair supplies a calculated net when none is given.

## 3. Register competitors and set starts

1. In **Setup → Competitors**, add entries or [import a roster](competitor-csv.md).
   Check names, SI card numbers, bibs and category assignments. For missing
   categories, use **Categories → Review Category Mismatches…** when offered.
   Assign anyone still unassigned in **Competitors**.
2. In **Setup → Start List**, set the interval and starters per time, then
   choose **Generate Start List**. Alternatively, import a starts CSV or IOF
   Start List XML. Review the [draw](start-list-draw.md) and resolve conflicts
   before using **Exports → Printable PDF...** for the start crew.
   **Lock this start list** disables generation and draw settings.
3. Check **Setup → Race File → Settings → Readiness** and **Setup → More... →
   Race Validator**. A category with entrants but no course needs attention
   even when Race Ops is enabled. Empty categories can remain for late entries.
   Under **Race File → Settings → SI Readout Settings**, check duplicate-card
   handling and alert sounds. Save and keep the clean pre-race copy.

**If a [late entry](late-import-operator-guide.md) turns Race Ops gray**, check
that person's category and drawn start time. To preserve a published draw,
edit just that person's **Start time** in Competitors and press Enter.
For a 9:00 race start and a 9:12 slot, enter `12:00` (minutes and seconds
after the race start). Opening Start List alone does not assign a time.

## 4. Monitor starts and run the finish

Radio-Oracle uses the race start time and each competitor's assigned delay.
There is no separate Start Race command. **Start SI** starts the card reader.

Connect a SPORTident station in **READOUT** or **SI MASTER** mode. Check the
reader status and the active race. In **Race Ops → Readouts**, use **Download
SI** for one card or **Start SI** for successive finishers. Keep each card
seated until the read finishes. Use **Stop SI** before switching back to
single-card downloads. Under **Race Ops → SI Settings**, the equivalent
commands are **Download SI Card**, **Start Continuous SI** and **Stop
Continuous SI**. Only the stop command is available during continuous readout.

- Check the latest name, card number and status. For an unmatched card,
  verify the runner's identity, select the competitor and choose **Assign**.
  Use **Edit** to inspect punches and times. **Race Ops → Finish Tickets**
  opens the same list. Choose **Ticket** to preview and print. Save periodically.
- Check **In Forest** against the start and finish crews' records. It lists
  runners whose drawn start has passed and who have no result. A scheduled
  start alone cannot confirm that someone started. For a confirmed non-starter,
  select the competitor in the manual Readouts row, choose **Did not start**
  (DNS) and **Add**.
- In a series, a unique course match can switch the active race. If the match
  is ambiguous the readout stays with the open race. Check the race name
  before correcting a result.

### Practice

Choose **Practice** as the competition type for an unscheduled session.
Desktop Race Ops opens even without controls, categories, a roster or a draw.
Prepare any courses you want scored first. Entering Race Ops with a connected
reader can start continuous readout automatically. A blank card can record
an in-forest start. That start alone leaves Results gray. Read the card again
after the run. **Awards Results** is hidden for Practice.

## 5. Review, publish and archive

Open **Results** during the race for preliminary standings. If it opens with
no ranked finishers, check **Race Ops → Readouts** for unmatched cards.
Check each category's places, points, times and statuses. After corrections,
choose **Results → Recalculate Results**, review changes and **Save Race**.
Recalculation preserves status-only entries such as DNS. Check **Awards
Results** for National or Regional championship awards.

| Goal | Desktop path under Results |
| --- | --- |
| Show live standings | **Live Results → Local Web Server → Start Web Server** for devices on the same Wi-Fi, or **Live Results → ROBIS** for a configured results service. |
| Print or share standings and splits | **Exports → Result Files** for reports, splits, CSV, HTML, text and raw readouts. |
| Send structured results | **Exports → JSON/XML → Export IOF Result List XML...** or the required JSON export. |
| Publish a website | **Exports → Cloudflare Website → Cloudflare Settings**, then **Publish or Update Results**. Use **View Published Results** after a successful publication. |
| Archive the race | **Exports → Export Race File Copy...** after saving the working file. Keep the series file too, if applicable. |

**Before publishing Official Results**, account for every entrant. The website
requires a unique, nonblank bib and a result or DNS for each competitor, no
Error statuses and no unmatched readouts. Keep the site preliminary while
resolving discrepancies. Republish after corrections.

**Transfer Cloudflare settings to Android**

1. Connect both devices to the same private network and check their clocks.
   Save the project, branch, account ID, API token and publishing mode in
   **Cloudflare Settings** on desktop. Choose **Transfer to Android**.
   Enter the current Race Password if prompted. If several interfaces are
   shown, choose the one that reaches the phone.
2. Keep the QR code private. It authorizes one encrypted download for two
   minutes. Anyone who sees the code could receive the token. Close the
   dialog to stop an unused transfer. Closing cannot recall a download.
3. In Android **Global Settings → Cloudflare Website**, choose **Scan desktop QR
   code**. Read the project, branch and previous-event warning. Choose
   **Replace settings** before expiry, or cancel to keep the existing
   settings. If the transfer fails or expires, create a new code.
4. Verify the destination and retention choice before publishing. This
   operation does not publish a race. Choose preliminary or official status
   separately. Neither the credentials nor the QR code belongs in a Race
   File or Race Series archive.

**When changing publishing devices**, transfer the latest Race File or series
and confirm the Pages project and branch on both devices. Choose **Retain
previous events** on desktop or **Retain previously published events** on
Android to start from that branch's deployed archive. This preserves other
events but cannot reconcile two different copies of the race you are updating.
Let one device finish publishing before the next starts. If the deployment
changes during preparation, check the current results and retry with the
latest race data. If an existing archive is incomplete, investigate the
missing files before publishing. **Replace previous events** on desktop and
**Remove all previous events when publishing** on Android intentionally
remove other events from the selected branch.

After publishing, use the verified link returned by the app. A preview
branch has its own URL. Treat the preview as public. If Cloudflare accepts a
deployment but verification fails, inspect the published site before retrying.
Record the new and previous deployment IDs. Check removed downloads by
their old URLs, including diagrams and elevation profiles. The previous
local copy does not automatically restore the public site. Follow the
[recovery procedure](cloudflare-phase8-recovery.md#recover-a-publication)
before another device publishes.

If a privacy check stops publication, inspect retained races as well as
the new one. Regenerate affected files privately and verify standings
and links. Replacing an archive does not revoke its older deployment URLs.

**What visitors can see.** On desktop and Android the Cloudflare website
includes names, clubs, bibs, results, splits and awards. Choose results-only
publishing to leave out course diagrams and elevation profiles. Visitors can open a name to see
splits and use **Downloads** for public copies. Filtering the table leaves
the complete published list in those files.

Use a directed pair such as `31,32` to find runners who went from 31 to 32.
Open a leg place to compare runners in that class. Ordered courses can
show time behind, ideal time and cumulative splits. Radio Sprint uses
**Sp** for the spectator and **B** for the beacon when roles are known.
With aliases enabled, finish tickets use these same labels, including
**Sp** on the first visit and **B** on return to a shared station. Turning
aliases off prints the physical station numbers on radio tickets. In split
PDFs, **See below** means the full order is printed beneath the summary.
See the [field checklist](cloudflare-phase9-field-acceptance.md#physical-field-checklist)
for the readout, print and publication checks.

The **2D course** diagram shows the ideal route for Radio-O Classic,
Foxoring and Sprint, including radio classes in a mixed event. A dashed
line marks the Sprint fast loop. When only complete station positions are
available, **Estimated ideal route** uses horizontal distances and ignores
terrain. Score-O has no prescribed route. On a runner's diagram, lines
connect recorded visits in punch order. A matching leg follows its
mandatory turns, in reverse order when traveled backward. These turns
add distance without adding controls or splits. A missing location
breaks the adjoining lines. Neither diagram represents a GPS track.

When you include course data, the website, printable HTML and split PDF
show elevation against distance along the saved course route, both in
meters. The profile describes the saved course even in free-order formats.
It does not measure an individual runner’s climb. An unavailable profile
means the route or its heights are missing or incomplete. On a free-order
IOF course, control heights alone cannot establish a route. Save an
analyzed route to include its profile. A flat line represents measured
heights. Results-only exports omit the chart and its
source data. Check all classes before publishing protected course details.

The website omits contact details, birth years, personal IDs and SI card
numbers. Station codes still identify the controls. Use the separate
organizer exports for a timing system that needs card numbers or IDs.
Review older publications separately. Publishing a new race preserves
the files for earlier events, including any personal information in them.

To prepare a preliminary website before the first finish, hold **Results**
for three seconds and use **Exports → Cloudflare Website**. Publishing still
requires an open race and valid settings. Other result exports stay disabled.

## Android

In **Create Race** or **Edit Race**, **Race Type** and **Band** correspond
to the desktop **Competition format**. **Level** corresponds to **Competition
type**. For a National Classic on 2m, select **Classic**, **2m** and
**National**. Verify the time limit and local start separately.

1. On **Races**, tap a saved race or use **+** to **Create Race**, **Open Race
   File**, **Import From ROBIS** or **Receive From Desktop**. For a desktop
   handoff, save first, then choose **Setup → Race File → Android... → Send
   Race To Android**. Scan the QR code over trusted Wi-Fi, confirm the import
   and tap the race.
2. Opening a race starts on **Categories**. The bottom tabs **Categories →
   Competitors → Readouts → Results** are available together. Follow that
   order even when Results is empty. Use **Import Data** on Categories or
   Competitors and select the intended data type, including **Competitor
   Starts** for prepared starts. You can also enter relative starts in the
   competitor editor. Check **Start List** in the Competitors display.
   Station code changes lock after a readout. If a series has multiple
   races, tap the race name in the toolbar to switch between them.
3. Grant USB permission and check the reader status. Monitor **Readouts**.
   Open the row menu and choose **Edit Readout** to correct a match. Use
   **Recalculate All Results** from Readouts or Results after corrections.
   From **Results**, choose **Share Results**, **Print**, **Results Service**
   or **Cloudflare Website** as needed.
4. If Android collected the results, bring that copy back to desktop. Save
   any desktop edits and select **Receive File From Android** in the same
   Android submenu. On Android, use Back to close the race, then the race
   row's **Send To Desktop** action. Verify the received race and readout
   counts before saving. For a series, pair **Series → Android... → Receive
   Series From Android** on desktop with **Send Race Series To Desktop**
   on Android.
