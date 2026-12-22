# Import competitors from WordPress

Use the desktop app to add approved registrations to an existing Race File or
Race Series. The [Radio-Oracle Registration plugin](https://github.com/OpenARDF/Radio-Oracle-Registration)
handles the store connection and translates the club's field names.

## Connect

1. Open the Race File or a member of the series. Prepare controls and
   categories first so the Competitors menu is enabled. Save any series edits.
2. In WordPress, open **Radio-Oracle → Device access**. Select the event and
   issue a roster token. Copy the events URL. Keep the token private.
3. In Radio-Oracle, choose **Setup → Competitors → Import → Import Competitors
   from WordPress...**. Paste the events URL and token into their separate
   fields. Use HTTPS. The isolated lab also accepts HTTP on the loopback address.
4. Select **Test connection** and check the event name. **Retrieve registrations**
   reads the complete roster, including the totals for that same snapshot.
   Either action can save the connection if you check **Remember this
   connection in the OS keyring** first.

A saved token belongs to one exact address. Leave the token field blank
to use it again. If the operating system's keyring is unavailable, enter
the token and leave the box unchecked. **Disconnect** removes local saved
access. Revoke a token separately in WordPress to stop its use on other
computers. Neither action deletes competitors already in a Race File.

## Review and add

- Compare the event name, retrieval time, orders, participants, payments
  and selections with the plugin preview. One person can enter several races.
- Choose a compatible Race File for each race you want to import. Check the
  format and band. An unsupported selection or a race without a suitable file
  stays visible. Other selections for that participant can still be imported.
- Check each name, club, SI number, rentals and payment status. Resolve
  conflicting cards, group quantities and incomplete names before importing.
  Pending payments and missing SI numbers require your judgment.
- Confirm the category and gender. An exact category name can suggest an
  existing category. A physical course such as Blue stays separate. The
  roster has no gender field. Choose a gender when the category leaves it
  open. You can leave a category unassigned and finish setup before the draw.
- Check each addition. Changing its category, gender or destination clears
  the affected approval. **Cancel** leaves the competitor lists untouched.
  **Add selected** makes a rollback backup for each affected race. It saves
  the selected series members together. For a standalone race, save the
  updated Race File yourself.

Reopen the import to check for new registrations. A registration ID links
one person to each race they entered. Repeating the import marks linked
entries as already imported or changed. Review changes manually. An empty
or failed retrieval cannot remove a competitor. Saved lists work offline.
Automatic updates, private organizer details and Android import are planned
in [later phases](multiplatform-roadmap.md#radio-oracle-client-milestones).

## Reproduce the Gray Owl test

Use only the isolated WordPress lab at `http://127.0.0.1:8787` with the
anonymized Gray Owl fixture. Save a temporary roster token in a private file
outside the checkout. Run `just wordpress-lab /path/to/private-token-file`.
Revoke the grant in WordPress and remove the temporary file afterward.

The test checks two independent reads, creates three practice races, saves
the additions and reopens them offline. It writes a prepared and an imported
`.roseries` file under `desktopApp/build/reports/wordpress-lab/`. Use copies
for evaluation. They contain a placeholder control, an Open category and
fictional gender assignments. The prepared foot race allows roster testing
while desktop creation of a new foot race remains unavailable.

| Gray Owl measurement | Expected |
| --- | ---: |
| Orders | 17 |
| Participants | 18 |
| Classic 80m | 7 |
| Radio Sprint | 7 |
| Foot orienteering | 18 |
| Total race entries | 32 |
| New competitors on repeat | 0 |
