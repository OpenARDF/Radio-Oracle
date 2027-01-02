# Import competitors from WordPress

Use the desktop app to add registrations and review changes in an existing
Race File or Race Series. The [Radio-Oracle Registration plugin](https://github.com/OpenARDF/Radio-Oracle-Registration)
handles the store connection and translates the club's field names.

## Event Directors start here

If you also administer the website, open **Radio-Oracle → Getting Started**
in the WordPress dashboard. Check which events the club has already set up
and [give each Event Director access](#authorize-an-event-director) to their
registrations, even if they plan to use Radio-Oracle later. Include your own
account if you’re also an Event Director.

For the first import on this computer, go to [Connect](#connect). If the
club has already set up your event and authorized your WordPress account,
**Connect Radio-Oracle** is the only WordPress page you need. Ask the
administrator to check **Authorized Users** if the page or event is missing.

For later events, open the prepared race or series, then **Setup →
Competitors → Retrieve registrations from WordPress...**. If the correct
**Events URL** and your personal **Registration token** are saved, leave the
token field empty. Select **Retrieve registrations**, choose your event if
asked, then [review and add](#review-and-add). You can skip **Test connection**,
**Device access** and **Organizer Check-in** for a competitor import.

Practice with the [standard Gray Owl import](gray-owl-director-trial.md#standard-event-director-import).

<a id="authorize-a-director"></a>

## Authorize an Event Director

In the WordPress registration plugin (evaluation build 0.3.1o), open
**Radio-Oracle → Authorized Users** as the website administrator. Select an
existing member and choose **Review access**. New members start with no
access. Their regular WordPress roles stay unchanged.

1. By default, Event Directors can view all the registration information
   your club makes available for their events. **Include personal information**
   (recommended) starts checked for new assignments when the club allows it.
   Clear this box to let this person build competitor lists without access
   to **Organizer Check-in**. Changes apply on the next
   request from every paired computer. The same **Registration token**
   continues to work for competitor lists.
2. Select **All current and future events** for club-wide access, **Selected
   events** for specific assignments, or **Named series**. To create a
   series first, open **New series**, name it, check its events and save.
   Editing that group changes access for everyone assigned to it. Each
   WordPress event may contain several races.
3. Review **From** and **Through** in the site time zone. The default covers
   one year beginning today. The last day is included. Choose **No expiration**
   only for continuing assignments. Select **Save access**.
4. Review the member again to suspend or resume access, revoke a lost
   device, or revoke all access. After full revocation, restoring permission
   requires pairing again. Resuming a suspended assignment keeps its pairings.

### Club-wide access settings

To stop downloads of personal information for every event, open
**Authorized Users → Club-wide access settings** and choose
**Block downloads of personal information**. This blocks Organizer
Check-in on the next request. Event Directors can still retrieve
registrations. Website administrators can still use **Organizer** in WordPress.
An offline copy can remain usable until its deadline or an online denial.

Review **Current permissions** before choosing **Allow downloads of personal information**.
The same Registration token will reopen check-in for approved Event Directors.
Anyone given registration access during the block keeps that restriction.

For one event, leave an unwanted field empty under **Event setup → Personal
information** to omit that answer from check-in. To stop asking
the question, have the store administrator remove it from the Ecwid
registration item. Neither step erases past orders.

## Give a volunteer temporary access

As the website administrator, you can use **Device access** to give an
assistant temporary, read-only access to one event without a WordPress
account. The assistant needs the **Events URL** and the **Registration token** you issue.
Give them both privately to enter in the desktop version of Radio-Oracle.
Members who already have access through **Authorized Users** can go
straight to **Connect Radio-Oracle**.

In **Radio-Oracle → Device access**, choose the event. **Issue 30-day Registration token**
lets assistants build competitor lists. They cannot open **Organizer Check-in**.
Never share your personal Registration token. Check the estimated expiration
before issuing and the actual date, time and time zone afterward.

Saving changes to that event in **Event setup** cancels its temporary
Registration token. Members keep the permissions you set in **Authorized Users**.

**Renew** creates a different token valid for 30 days from renewal.
Replace it on each computer using that token. The old token stops working
immediately. **Revoke** ends access without issuing a replacement. Both
leave the **Events URL**, personal access and existing competitors unchanged.
Personal tokens from **Connect Radio-Oracle** follow the member's access dates.

## Connect

For the Gray Owl trial, use Radio-Oracle 1.0.60o with plugin 0.3.1o.
Pair each Event Director computer once. One **Registration token** works
for competitor lists and, when authorized, **Organizer Check-in**.
Keep a valid pairing from 0.3.1n. If the computer was last paired before
0.3.1n, pair it again. A computer that
was shared with assistants should use **Device access** instead.

1. Open the Race File or a member of the series. Prepare controls and
   categories first so the Competitors menu is enabled. Save any series edits.
2. In WordPress, open **Connect Radio-Oracle**, check **Available events**,
   keep or edit the **Device name** and select
   **Pair device**. If the event is missing, ask the administrator to check
   your assignment. If you are using **Device access**, use the **Registration token**
   for your event. Choose **Copy Events URL and Registration token** before leaving the page.
3. In Radio-Oracle, open **Setup → Competitors → Retrieve registrations from
   WordPress...** and choose **Paste Events URL and Registration token**.
   This fills in both fields. Check the address before connecting. Clear
   your clipboard afterward. To enter them separately, paste **Events URL**,
   then select **Show Registration token** and paste the value into **Registration token**.
   Use HTTPS. The isolated lab also accepts HTTP on the loopback address.
4. On a trusted computer, you can select **Save the Registration token in
   this computer’s password manager** to use it in both windows without
   another paste. Anyone using that saved token can see the information
   you can see. Leave the box unchecked on a shared computer.
5. Select **Retrieve registrations**. If **Choose WordPress event** appears, pick
   the right event. Compare the first eight characters of the **Event ID** to distinguish similar names.
   The download continues automatically. Verify the event name and counts
   before matching races. If access is denied, check the **Events URL** and
   **Registration token** or ask the website administrator to check your assignment.

**Test connection** optionally checks access without downloading participants.
After **Success**, select **Retrieve registrations**. Either successful
action can save the Registration token if you checked the box first.
Radio-Oracle never needs your WordPress password.

The connection can be reused across events. The active session keeps
refreshing only the event selected for that session. To switch, choose
**Stop and disconnect session** and reconnect. If access is withdrawn,
polling stops and the existing Race File stays intact.

A saved **Registration token** belongs to one exact address. Leave the field blank
to use it again. If the computer’s password manager is unavailable, enter
the **Registration token** and leave the box unchecked. **Disconnect** removes local saved
access. Revoke the **Registration token** in WordPress to stop its use on other
computers. Neither action deletes competitors already in a Race File.

## Review and add

- Check the event name, retrieval time, orders, participants, payments
  and race selections. One person can enter several races. If the totals
  look wrong, ask the administrator to check **Registrations** in WordPress.
- In the preview, **Choose Race File** selects the race that receives those
  entries. Repeat for each unmatched race in the window. Check the
  format and band. An unsupported selection or a race without a suitable file
  stays visible. Other selections for that participant can still be imported.
- **Practice** includes new participants automatically in the batch. They
  need a paid registration, one named participant, a valid available SI
  number or a rental, a clear category match and no warnings. There is no
  Add checkbox for these rows. The same rule applies to late registrations.
- **Championships and all other levels** require you to check each new
  participant. The level comes from the destination Race File. Changing
  destinations clears earlier decisions and recalculates the additions.
- **Review exceptions** such as pending payments, missing SI numbers without
  rentals, matching names, possible replacements and unclear categories.
  Resolve conflicting cards, group quantities and incomplete names before
  importing. Approve corrections to existing competitors separately at every level.

WordPress registrations have no gender field. A named category supplies its configured
setting. When a Practice registration omits the category and the race has
just one category set to Open, Radio-Oracle uses it. Open requires no gender
selection in Practice. The Race File still stores a gender, so the dialog
shows the category's editable default. A physical course such as Blue stays
separate. Changing a category or gender clears a manual approval.

**Apply** imports the batch and makes a rollback backup for each affected
race. **Cancel** leaves the competitor lists untouched. Radio-Oracle saves
the selected series members together. Save standalone Race Files yourself.

## Registrations requiring review

After **Apply**, each race has three counts. **Added** counts new competitors.
**Reviewed** counts decisions about existing competitors, including a decision
to keep a local value. **Pending** counts entries that still need attention.
One person can have several race entries. For example, Gray Owl has 18 people
and 32 race entries. After the first Practice import, seven people still need
review across 13 race entries. A missing card and pending payment for the same
race count as one entry.

1. Choose **Registrations requiring review** on the summary. To come back later, use
   the red **Registrations requiring review** button beside **Competitors**.
   Its number counts remaining race entries across the series. It opens the
   last download immediately. A gray button means you need to retrieve
   registrations or that review is complete.
   Radio-Oracle compares the download with the open Race Files each time.
2. Choose a race or type a name or reason, such as `payment`. Choose
   **Review** beside the person's name. Check the race on each decision.
   **All registrations** takes you back to race matching and the full list.
3. For a missing SI number, enter a card for this race or leave it empty
   to add the competitor without one. Radio-Oracle checks the number against
   existing and incoming cards for this race. It leaves WordPress unchanged.
   Check any payment warning separately with the organizer.
4. Choose **Approve addition** for the race or **Leave for later**. A
   deferred entry stays available for review. **Close** collapses the details.
   **Apply** includes every approval and all automatic Practice additions,
   even when a filter hides them. **Cancel** discards the current choices.
   An earlier import remains in place.

Choose **Finish** to return to the race. The **Competitors** heading shows
the competitor count for the selected race on desktop and Android. On Android a
filter that hides competitors shows both the visible and total counts.

## Refresh and review changes

Reopen **Retrieve registrations from WordPress...** to retrieve the latest registrations, or
use **Refresh now** in an open review. A saved registration ID identifies
the same entrant in each race. Radio-Oracle recognizes previously linked
Race Files even when a race no longer appears in WordPress. **Show unchanged**
expands entries that have already been reviewed at their current revision.

If data changes during review, **Review latest** opens the new list and
clears earlier approvals. Until then, you can read the previous list but
cannot apply it. A failed or incomplete refresh keeps the last good list
and blocks changes until a successful refresh. Saved races work offline.

| What you see | What to do |
| --- | --- |
| Updated registration | Compare the local and WordPress values. Check only the fields you want to replace. Then approve the change for the named race. |
| Keep race-day edit | The local value differs from the last reviewed source. Use the competitor editor if a correction is still needed. An assigned SI number or a readout also protects the card. |
| Possible replacement | A line disappeared and another appeared on the same order. Confirm the person before linking the new line. A family order can have several candidates. Add separately only for a distinct entrant. |
| Cancelled, refunded or other payment issue | Check with the organizer. Marking it reviewed records the revision and keeps the competitor. A refund can concern a different person on the order. |
| Missing or no longer entered | Verify the registration and race mapping. Even a complete empty response leaves the competitor list intact. |
| Older import | Phase 1 links lack field and order comparisons. Verify the data, mark it reviewed and save to establish the reference for future refreshes. Until then, check differences manually. |

**Awaiting approval** means the selected change will stay out of the batch
until you approve it. For example, if the club is now empty in WordPress,
**Approve club removal for Orienteering** clears the club in that race.
When the same correction is safe in several races, a second button lists
those races. Read the names before using it. Card assignments, replacements
and individual Championship additions need separate decisions.

**Ready to apply** means the decision is included in the count on **Apply**.
Changing the field selection withdraws that approval. **Keep local values**
accepts the new registration without replacing those fields. **Leave for
later** keeps the decision open and excludes that race from a group approval.

**Apply** records the reviewed revision, requested course and rental
information. Category changes require separate review in the local race.
Registration review preserves category assignments, gender, start times,
race numbers, results and punches. Recheck the totals and save standalone
edits before closing the race.

### Optional polling

**Automatic checks off** is the default. Choose an interval of 1, 5, 15 or 30 minutes
to keep checking while working in the open race. Close the dialog with
**Cancel** to discard approvals and leave enabled polling running. The
status line shows the last successful check and flags changes. Reopen the
import to review them. A timer never applies changes.

Choose **Automatic checks off** to stop the timer, or **Stop and disconnect session**
to clear the downloaded registrations and **Registration token**. Changing races stops automatic checks. Within the same
series you can still review the last download. Closing the app, switching
series, losing access or reaching the known expiration clears that review. To remove a
saved **Registration token** as well, use **Disconnect** on the connection screen.
**Organizer Check-in** uses the same Registration token. Radio-Oracle
requests personal information only when you open or refresh the check-in list.
Android import remains
[a later phase](multiplatform-roadmap.md#radio-oracle-client-milestones).

## Organizer Check-in

Personal information such as phone numbers, email addresses, vehicle
descriptions and license plate numbers can help keep participants safe.
If a participant is overdue, the Event Director can use **Organizer Check-in**
to look up their phone number and identify their car in the parking lot.
Radio-Oracle keeps these details out of competitor lists, scoring and
published results.

Use a trusted desktop with the appropriate Race File open. This read-only
view lets you look up answers without changing attendance or competitor records.

1. Choose **Setup → Competitors → Organizer Check-in...**. Check the
   **Events URL**. If **Registration token · Saved** appears, leave the
   field empty. Otherwise enter the same **Registration token** you used
   for import. If this is your first visit, follow [Connect](#connect)
   to pair the computer and paste the two values together here.
2. Select **Load check-in**. Choose the event if asked. With registration
   access only, you can still build competitor lists. Ask your website
   administrator to review **Include personal information** and
   **Club-wide access settings** under **Authorized Users**. After a change
   to these settings, select **Load check-in** with the same Registration token.
   If WordPress rejects the token itself, check the token and your event
   assignment. Temporary **Device access** never includes check-in.
3. Verify the event name and last refresh. Use **Search registrations** to
   find a name, SI number, email, phone, vehicle, plate or note. Under
   **Personal information**, select a name to reveal the
   details. Select it again to collapse them. **Lock** hides the list. A saved Registration
   token can reopen it. Lock the computer when you step away.

The list covers the whole event. **Not linked here** means the open race
has no unique match by event and registration ID. A participant may be
entered in a different race. The local competitor name and SI assignment
appear only for an unambiguous match. When the Race File already has
WordPress links, an unrelated event cannot be opened.

Extra maps are counted by order. A repeated answer on a shared order
counts once. Confirm positive shared quantities at check-in. Missing or
conflicting answers need review and do not contribute to the total.
An explicit zero remains visible. A caption such as `0~ The map with my
entry is enough` is preserved. Searching does not change the event totals.

Choose **Refresh** after a correction in the store. The summary shows new,
updated and missing registrations since the last read. A network failure
or partial read keeps the previous view. An access denial clears it.
Checking for new registrations never downloads personal information.
These details stay out of Race Files, series archives, scores, results,
printouts, exports and diagnostics.

### Offline access and cleanup

- Before leaving network coverage, choose **Save offline up to 24 hours**.
  Radio-Oracle keeps a single encrypted copy for the current computer user.
  The earlier of the 24-hour limit and the access deadline reported by
  WordPress determines expiration. Replacing it requires confirmation.
  Online refreshes for the same **Registration token** and event update the copy without
  extending its deadline.
- Choose **Lock**, then **Open offline** to verify a known entry without
  contacting WordPress. Keep the same **Events URL** to use a saved
  Registration token. If you chose to enter it each time, enter it again.
- At event end, choose **Purge offline copy → Confirm purge** on each
  computer. **Lock** alone leaves the copy and saved access in place.
  Use **Disconnect** in **Retrieve registrations from WordPress...** to
  remove the saved Registration token for both tasks. Revoke the device
  in **Connect Radio-Oracle** if it should no longer have access.
- A check-in denial clears the view and the matching offline copy.
  Retrieving registrations also removes a matching copy if WordPress
  reports that check-in or event access has ended. A disconnected computer
  can still open the copy until its original deadline. Radio-Oracle removes
  expired copies while running or at the next startup.

## Reproduce the Gray Owl test

Use only the isolated WordPress lab at `http://127.0.0.1:8787` with the
anonymized Gray Owl fixture. Use either a temporary grant or a lab member
authorized for all three test events. Save a **Registration token** in a private file
outside the checkout. Run `just wordpress-lab /path/to/private-token-file`.
Revoke the grant in WordPress and remove the temporary file afterward.
The lab selects the unique Gray Owl fixture by name and pins its event ID.
The interactive app lets the Event Director make that choice.

To include check-in, use a test Event Director with **Include personal information** checked and
an expiration date. Run `just wordpress-organizer-lab /path/to/private-token-file`
with a single file outside the checkout. Revoke the test access and remove
the file afterward. The two tests verify all 18 fictional contacts and vehicles,
17 orders, 32 local race links, separation of personal information and offline reopening.
They simulate a previous phone number locally and refresh from the test
store. The temporary encrypted copy is purged. For a manual check, search
for `LAB301` and verify Aster Owl. Birch Owl shares that order.

The test verifies two independent reads and uses a third live read to
refresh a simulated earlier set of registrations. It advances the polling timer in the
test. No order changes are needed. It writes five `.roseries` files under
`desktopApp/build/reports/wordpress-lab/`. Use copies for evaluation.

- **Prepared** starts empty. With no individual approvals, Practice includes
  4 Classic, 4 Sprint and 11 foot entries. The other 13 require review.
- **Championship** starts empty at National level. The same registrations
  add zero without approval.
- **Imported** holds all 32 race entries after review. Reopen it offline.
- **Before refresh** has 31 race entries. Daisy is absent, Birch has an
  earlier line ID and Fern has an old club, a local surname and SI card 654321.
- **After refresh** has 32 entries. Practice automatically includes Daisy
  in foot orienteering when the operator applies the batch.
  Birch keeps the existing competitor ID and Fern keeps the local surname
  and card in all three races. A repeat review proposes no changes.

The lab uses a placeholder control, an Open category and fictional gender
assignments. The prepared foot race tests traditional orienteering alongside
the two radio races. Additional in-memory cases
cover a cancelled order, a partial refund, a missing participant and a
dropped Sprint selection.

| Gray Owl measurement | Expected |
| --- | ---: |
| Orders | 17 |
| Participants | 18 |
| Classic 80m | 7 |
| Radio Sprint | 7 |
| Foot orienteering | 18 |
| Total race entries | 32 |
| New competitors on repeat | 0 |
