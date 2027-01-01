# Gray Owl director trial

Practice the handoff from a club webmaster to an event director. Use only the
private OpenARDF lab, the Ecwid development store and copies of the five
Gray Owl series files. All entries are fictional. Each series has placeholder
controls and an Open category. Keep the originals for another run.

**Expected result** — 17 orders, 18 people, 32 race entries. Seven people
entered both radio races and a foot course. The other 11 entered only a
foot course. The exercise needs no checkout or edits to orders.

## Quick start with Device access

This optional exercise tests temporary access for an assistant. For the
usual event director workflow, start with section 1.

- [ ] Open a fresh copy of **Gray Owl - Prepared.roseries**. Under **Setup →
  Competitors**, check **Competitors (0)**. **Registrations requiring review**
  is disabled. Locate **Retrieve registrations from WordPress...** on the left.
- [ ] In WordPress, open **Radio-Oracle → Device access** and select **Gray
  Owl registration lab**. Check the **Events URL** and the estimated expiration.
  **Issue 30-day Roster token** creates the first token. If you see **Renew
  30-day Roster token**, proceed only if it is safe to replace that lab token.
  Check **Expires** and verify that the **Events URL** stayed the same.
- [ ] Select **Copy Events URL and Roster token**. In **Retrieve registrations from WordPress...**,
  choose **Paste Events URL and Roster token**. Check **Events URL** and the
  masked **Roster token**. Clear the clipboard. Choose **Test connection**.
  Check for green **Success**, **Gray Owl registration lab** and the suggestion
  to select **Retrieve registrations**. Then select **Retrieve registrations**.
  Match all three races to their Race Files and continue with section 3.
- [ ] Revoke the temporary **Roster token** after the trial. Use sections 1
  and 2 for the separate member access exercise before testing section 4.

## 1. Webmaster · confirm the event and grant access

- [ ] Open the [local WordPress dashboard](http://127.0.0.1:8787/wp-admin/).
  In **Radio-Oracle → Event setup**, select **Gray Owl registration lab**.
  Check the five expert colors under Orienteering, 80m Classic, radio Sprint,
  both equipment rental answers and Private registrant information. Leave the
  Store page in draft.
- [ ] Open **Registrations**. Expect 16 paid orders and one pending, two SI
  rentals, two receiver rentals and seven people missing SI numbers. Aster
  and Birch share one order. Keep both people.
- [ ] In [Authorized Users](http://127.0.0.1:8787/wp-admin/admin.php?page=ror-authorized-users),
  select **gray-owl-director**, then **Review access**. Start with no access.
  Choose **Organizer (includes private registrant information)** and **All current and future
  events**. Set **Through** to the last trial day in the site time zone and
  choose **Save access**. Leave the WordPress role at Subscriber.

## 2. Director · connect from a separate browser window

- [ ] Use a private window for the director. Sign in and open
  [Connect Radio-Oracle](http://127.0.0.1:8787/wp-admin/admin.php?page=ror-connect).
  Look for three events, including **Gray Owl registration lab**. Note the first eight characters
  of its **Event ID** in case two names look alike.
- [ ] Enter **Device name**, choose **Roster token** and **Pair device**.
  Confirm **Token expiration**, then select **Copy Events URL and Roster token**. Keep the
  clipboard contents out of screenshots, feedback and files.
- [ ] In the evaluation app use **Setup → Race File → Load Race File...** to
  open a copy of **Gray Owl - Prepared.roseries**. Choose a member race in
  the top selector. Open **Setup → Competitors → Retrieve registrations from
  WordPress...**. Select **Paste Events URL and Roster token** and check the **Events URL**.
  Leave the option to save the **Roster token** unchecked for this exercise.
- [ ] Choose **Test connection**, then Gray Owl. Check the name and **Event ID**.
  Choosing an event is an intermediate step. Check that **Failed** does not
  appear while you are choosing. The test finishes with **Success** without reading participants. Choose
  **Retrieve registrations**. If prompted to choose an event, selecting it
  completes the action. Match each selection to the Race File of the same
  name. Repeat this connection step for the other series as needed.

## 3. Director · compare the two approval policies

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

## 4. Director · check in and clean up

- [ ] With **Imported** open, use **Setup → Competitors → Organizer Check-in...**.
  Enter the **Events URL** and try the **Roster token**. Choose **Load check-in**
  and verify access is denied. Pair a device in a second director tab with
  **Organizer token** selected. Use **Copy Events URL and Organizer token**
  in WordPress. In Radio-Oracle, choose **Paste Events URL and Organizer token**
  and **Load check-in**. Search
  for `LAB301` and open Aster Owl.
- [ ] Choose **Save offline up to 24 hours**, then **Lock**. Skip this save
  if it would replace an unrelated offline copy. Enter only the
  **Organizer token**, choose **Open offline** and repeat the search. Select **Purge
  offline copy → Confirm purge**, then lock. Offline access can outlast
  online revocation until the next denial or the local deadline.

## 5. Webmaster and director · verify withdrawal

- [ ] The webmaster changes the assignment to **Selected events** with only
  Gray Owl checked. Reload **Connect Radio-Oracle** as director. Expect one
  event. Check **Suspend access** and save. Test both devices online. Expect
  denial. Resume and verify access returns.
- [ ] Choose **Revoke access and all devices**. Look for red **Failed** and a
  recovery instruction when trying each old token. Confirm both old tokens fail
  online and the director can no longer pair. If you saved the test connection,
  disconnect it in the app. Close private tabs, clear copied tokens and sign
  out of both accounts. Imported competitors remain available.
- [ ] Record which step needed help, the expected and actual counts, app
  and plugin versions, and whether you could finish independently. Omit
  credentials, order identifiers and private fields from feedback.

For troubleshooting, see the [operator guide](wordpress-registration.md).
A private hosted trial must also verify HTTPS, separate sign-ins, authenticated
REST requests and cache exclusions. Local results do not establish hosted
readiness.
