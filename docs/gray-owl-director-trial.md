# Gray Owl Event Director trial

Practice the handoff from a club webmaster to an Event Director. Use only the
private OpenARDF lab, the Ecwid development store and copies of the five
Gray Owl series files. All entries are fictional. Each series has placeholder
controls and an Open category. Keep the originals for another run.

**Expected result** — 17 orders, 18 people, 32 race entries. Seven people
entered both radio races and a foot course. The other 11 entered only a
foot course. The exercise needs no checkout or edits to orders.

## Independent first-use test

Begin at the [local WordPress dashboard](http://127.0.0.1:8787/wp-admin/).
The goal is to let the designated Event Director build a competitor list for
Gray Owl alone. Use only the guidance inside WordPress and Radio-Oracle.
Close this guide until the attempt ends. If you have to guess, record the
page title, the wording and what you expected to happen.

Afterward, use the checks below to verify the result. Keep the first
unassisted attempt separate from any guided follow-up.

<a id="standard-director-import"></a>

## Standard Event Director import

Use **Connect Radio-Oracle** for this exercise. The administrator prepares
the event and grants access. The Event Director pairs each computer once, then
retrieves registrations for the events they manage. Temporary assistant
access, **Organizer Check-in** and testing a connection separately are optional.

### 1. Administrator · prepare the event and grant access

Skip this section if the Event Director already has access to the prepared event.

- [ ] In the [local WordPress dashboard](http://127.0.0.1:8787/wp-admin/),
  open **Radio-Oracle → Getting Started**. For a preview, select
  **Registrations** and choose **Gray Owl registration lab**.
  Check 17 orders, 18 participants, 32 race entries and seven registrations
  requiring review. Pine Owl should have two explanations beside the name.
  **Store connection** and **Event setup** are already prepared for this lab.
- [ ] Under [Authorized Users](http://127.0.0.1:8787/wp-admin/admin.php?page=ror-authorized-users)
  choose **gray-owl-director** under **Site member**, then **Review access**.
  Keep **Include personal information** (recommended) checked for this new assignment. Choose
  **Selected events** and **Gray Owl registration lab**
  alone. Set **Through** to the last trial day, select **Save access** and
  check **Active**. Keep the Subscriber role. A club-wide grant can cover
  future events without a new assignment for every event.

### 2. Event Director · connect this computer once

- [ ] In Radio-Oracle, open a fresh working copy of **Gray Owl - Prepared.roseries**
  using **Setup → Race File → Load Race File...**. Select a race in the series.
  Under **Setup → Competitors**, expect **Competitors (0)**.
- [ ] If this computer already has a valid personal **Registration token** saved with 1.0.60n or later
  for the correct **Events URL**, skip pairing and pasting. A temporary
  assistant token from an earlier trial does not test member access.
- [ ] Otherwise, sign in to WordPress as **gray-owl-director** in a separate
  browser window. Open [Connect Radio-Oracle](http://127.0.0.1:8787/wp-admin/admin.php?page=ror-connect).
  Verify Gray Owl under **Available events**. Keep or edit the proposed
  **Device name**.
  Select **Pair device**. Choose **Copy Events URL and Registration token**.
- [ ] In Radio-Oracle open **Setup → Competitors → Retrieve registrations from
  WordPress...**. If the earlier assistant preview opens, choose **Stop and
  disconnect session** to return to the two fields. When pairing, select
  **Paste Events URL and Registration token** even if the earlier assistant token
  is saved. Check the **Events URL** and clear the clipboard. On a trusted
  test computer, select **Save the Registration token in this computer’s
  password manager** to test check-in without a second paste. Leave it
  unchecked if you need to preserve another saved token. Keep tokens
  out of feedback and screenshots.

### 3. Event Director · retrieve and apply registrations

- [ ] Select **Retrieve registrations**. With only Gray Owl assigned, the
  preview should open directly. With several events, choose Gray Owl when
  prompted. Verify the event name before continuing.
- [ ] In the **Gray Owl registration lab** window, use **Choose Race File**
  below each race to select the matching race. The current desktop build
  still needs all three choices. Scroll inside the window to find 80m and
  Sprint. The main **Race/Series** selector changes which list you are viewing.

| Race File | All entries | Practice automatic | Needs review |
| --- | ---: | ---: | ---: |
| 80m | 7 | 4 | 3 |
| Sprint | 7 | 4 | 3 |
| Orienteering | 18 | 11 | 7 |
| Total | 32 | 19 | 13 |

- [ ] **Prepared** is an empty Practice series. Before approving anyone, check
  that **Apply** shows 19 additions across the three races. Open needs no
  gender selection. Apply the batch. Compare the summary with the table.
  Expect **7 registrants · 13 race entries** still to review.
- [ ] Confirm the **Registration import complete** window says the changes
  were saved. Choose **Registrations requiring review** to handle exceptions.
  Each registration can need attention in several races. Leave unresolved
  entries for later. On returning to **Competitors**, check the saved totals.

**End of the standard import.** When all planned lab tests are finished,
remove only the test access you issued. An Event Director using continuing club
access can keep the pairing. The following checks are separate tests.

## Additional review and refresh tests

- [ ] To verify the original registration setup, inspect the five expert
  colors, 80m Classic, radio Sprint, both rental choices and personal information
  in **Event setup**. Expect 16 paid orders, one pending, two SI rentals and
  two receiver rentals. Aster and Birch have separate lines on one order.
- [ ] For a multi-event assignment, try **Test connection**. Pick the event
  by name and **Event ID**. The event picker should continue the request
  without an error. Confirm **Success** without downloading participants.
  Use **Retrieve registrations** to download and check for duplicates.
- [ ] Choose **Registrations requiring review**. Expect seven people. Filter by Sprint
  to see three, then search for `payment` to find Pine Owl. Check both the
  missing SI number and pending payment. Choose **Leave for later**.
- [ ] Return to **All races** and clear the search. Review Aster Owl,
  leave the SI number empty and approve the Orienteering addition. Expect
  **1 new · 0 reviewed**. Cancel. Use the race selector to check that the
  **Competitors** counts are 4, 4 and 11. Reopen **Registrations requiring
  review (13)** beside Competitors and verify that without reconnecting all 13 are
  still pending. Cancel.
- [ ] Load a copy of **Championship**. Choose the same three destinations.
  All three races are National. Expect zero additions until individual
  approval. Choose Open and a fictional gender for one eligible test
  entrant. Check the box and verify one proposed addition.
  Cancel and confirm **Competitors (0)** for each race.
- [ ] Load **Imported** to see all 32 reviewed race entries. Reopen the
  import and match all races. Expect zero duplicates. Use **Show unchanged**
  to inspect linked names.
- [ ] Load a copy of **Before refresh**. It simulates an earlier list with 31
  entries. Refresh from WordPress. Check Daisy's automatic Practice entry,
  confirm Birch's replacement and select Fern's club change for Orienteering.
  Expect **Awaiting approval** and **1 new · 1 reviewed**. Approve the club
  removal for Orienteering alone. Expect **1 new · 2 reviewed**. Select the
  club change for 80m and approve it for the two remaining named races, 80m
  and Sprint. Expect **1 new · 4 reviewed**. Apply, finish and compare with
  **After refresh**. Verify Fern's local surname and card 654321 in all
  three races. Expect 32 entries and no further changes on repeat.

## Optional · Organizer Check-in

- [ ] Under **Authorized Users**, confirm **Include personal information**
  is checked for the test member. Verify that **Club-wide access settings**
  shows **Organizer Check-in allowed**. Can the administrator explain how to change access
  for this person and for the whole club?
- [ ] With **Imported** open, choose **Setup → Competitors → Organizer Check-in...**.
  Verify the **Events URL** and **Registration token · Saved**. Leave the
  field empty. If you skipped saving, enter the same **Registration token**.
  Choose **Load check-in**. Expect all 18 participants without another
  pairing. Imagine a participant is overdue. Search for `LAB301` and select
  Aster Owl under **Personal information**. Find the phone number and license
  plate. Verify that both stay out of competitor lists and published results.
- [ ] Choose **Save offline up to 24 hours**, then **Lock**. Skip this save
  if it would replace an unrelated offline copy. Choose **Open offline**,
  reusing the same Registration token, and repeat the search. Select
  **Purge offline copy → Confirm purge**, then lock. Offline access can
  outlast online revocation until the next denial or the local deadline.
- [ ] Have the administrator clear **Include personal information**
  for the test member and save. Confirm **Load check-in** explains that the
  Event Director can still build competitor lists and who can authorize
  check-in. Verify **Retrieve registrations** still works. Restore permission and reopen
  check-in with the same Registration token.

## Optional · administrator and Event Director verify withdrawal

- [ ] For the multi-event test, begin with access to several lab events.
  The administrator changes the assignment to **Selected events** with only
  Gray Owl checked. Reload **Connect Radio-Oracle** as the Event Director. Expect one
  event. Check **Suspend access** and save. Test import and check-in online. Expect
  denial. Resume and verify access returns.
- [ ] Choose **Revoke access and all devices**. Look for red **Failed** and a
  recovery instruction when trying the revoked Registration token. Confirm both tasks fail
  online and the Event Director can no longer pair. If you saved the test connection,
  disconnect it in the app. Close private tabs, clear copied tokens and sign
  out of both accounts. Imported competitors remain available.
- [ ] Record which step needed help, the expected and actual counts, app
  and plugin versions, and whether you could finish independently. Omit
  credentials, order identifiers and personal information from feedback.

## Quick start with Device access

This optional exercise tests temporary access for an assistant. For the
usual Event Director workflow, start with section 1.

- [ ] Open a fresh copy of **Gray Owl - Prepared.roseries**. Under **Setup →
  Competitors**, check **Competitors (0)**. **Registrations requiring review**
  is disabled. Locate **Retrieve registrations from WordPress...** on the left.
- [ ] In WordPress, open **Radio-Oracle → Device access** and select **Gray
  Owl registration lab**. Check the **Events URL** and the estimated expiration.
  **Issue 30-day Registration token** creates the first token. If you see **Renew
  30-day Registration token**, proceed only if it is safe to replace that lab token.
  Check **Expires** and verify that the **Events URL** stayed the same.
- [ ] Select **Copy Events URL and Registration token**. In **Retrieve registrations from WordPress...**,
  choose **Paste Events URL and Registration token**. Check **Events URL** and the
  masked **Registration token**. Clear the clipboard. Choose **Test connection**.
  Check for green **Success**, **Gray Owl registration lab** and the suggestion
  to select **Retrieve registrations**. Then select **Retrieve registrations**.
  Match all three races to their Race Files and continue with section 3.
- [ ] Revoke the temporary **Registration token** after the trial. Use sections 1
  and 2 for the separate member access exercise. Assistants cannot open **Organizer Check-in**.

For troubleshooting, see the [operator guide](wordpress-registration.md).
A private hosted trial must also verify HTTPS, separate sign-ins, authenticated
REST requests and cache exclusions. Local results do not establish hosted
readiness.
