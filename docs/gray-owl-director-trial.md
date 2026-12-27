# Gray Owl director trial

Practice the handoff from a club webmaster to an event director. Use only the
private OpenARDF lab, the Ecwid development store and copies of the five
Gray Owl series files. All entries are fictional. Each series has placeholder
controls and an Open category. Keep the originals for another run.

**Expected result** — 17 orders, 18 people, 32 race entries. Seven people
entered both radio races and a foot course. The other 11 entered only a
foot course. The exercise needs no checkout or edits to orders.

## 1. Webmaster · confirm the event and grant access

- [ ] Open the [local WordPress dashboard](http://127.0.0.1:8787/wp-admin/).
  In **Radio-Oracle → Event setup**, select **Gray Owl registration lab**.
  Check the five expert colors under Orienteering, 80m Classic, radio Sprint,
  both equipment rental answers and separate organizer fields. Leave the
  Store page in draft.
- [ ] Open **Registrations**. Expect 16 paid orders and one pending, two SI
  rentals, two receiver rentals and seven people missing SI numbers. Aster
  and Birch share one order. Keep both people.
- [ ] In [Authorized Users](http://127.0.0.1:8787/wp-admin/admin.php?page=ror-authorized-users),
  select **gray-owl-director**, then **Review access**. Start with no access.
  Choose **Organizer including private details** and **All current and future
  events**. Set **Through** to the last trial day in the site time zone and
  choose **Save access**. Leave the WordPress role at Subscriber.

## 2. Director · connect from a separate browser window

- [ ] Use a private window for the director. Sign in and open
  [Connect Radio-Oracle](http://127.0.0.1:8787/wp-admin/admin.php?page=ror-connect).
  Look for three events, including **Gray Owl registration lab**. Note its
  short ID in case two names look alike.
- [ ] Name the device, choose **Roster** and **Pair device**. Keep this tab
  open. Copy the events URL and then the token under **Show token to copy**.
  The token appears only once. Keep it out of screenshots, feedback and files.
  Only WordPress needs a password.
- [ ] In the evaluation app use **Setup → Race File → Load Race File...** to
  open a copy of **Gray Owl - Prepared.roseries**. Choose a member race in
  the top selector. Open **Setup → Competitors → Import → Import Competitors
  from WordPress...**. Enter the URL first and then the roster token. Leave
  the keyring unchecked for this exercise.
- [ ] Choose **Test connection**, then Gray Owl. Check the name and short ID.
  The test finishes on selection without reading participants. Choose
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
  gender selection. Apply the batch. Use the top selector to check each count.
  Leave the exceptions for review.
- [ ] Load a copy of **Championship**. Choose the same three destinations.
  All three races are National. Expect zero additions until individual
  approval. Choose Open and a fictional gender for one eligible test
  entrant. Check the box and verify one proposed addition.
  Cancel and confirm the roster stays empty.
- [ ] Load **Imported** to see all 32 reviewed race entries. Reopen the
  import and match all races. Expect zero duplicates. Use **Show unchanged**
  to inspect linked names.
- [ ] Load a copy of **Before refresh**. It simulates an earlier list with 31
  entries. Refresh from WordPress. Check Daisy's automatic Practice entry,
  confirm Birch's replacement and approve Fern's club change in each affected
  race. Keep Fern's local surname and card 654321. Apply and compare with
  **After refresh**. Expect 32 entries and no further changes on repeat.

## 4. Director · check in and clean up

- [ ] With **Imported** open, use **Setup → Competitors → Organizer Check-in...**.
  Enter the URL and try the roster token. Choose **Load check-in** and verify
  access is denied. Pair a separate **Organizer** token in a second director
  tab. Load check-in with that token. Search for `LAB301` and open Aster Owl.
- [ ] Choose **Save offline up to 24 hours**, then **Lock**. Skip this save
  if it would replace an unrelated offline copy. Enter only the organizer
  token, choose **Open offline** and repeat the search. Select **Purge
  offline copy → Confirm purge**, then lock. Offline access can outlast
  online revocation until the next denial or the local deadline.

## 5. Webmaster and director · verify withdrawal

- [ ] The webmaster changes the assignment to **Selected events** with only
  Gray Owl checked. Reload **Connect Radio-Oracle** as director. Expect one
  event. Check **Suspend access** and save. Test both devices online. Expect
  denial. Resume and verify access returns.
- [ ] Choose **Revoke access and all devices**. Confirm both old tokens fail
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
