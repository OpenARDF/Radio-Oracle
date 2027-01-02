# Radio-Oracle Multiplatform Roadmap

Status reviewed: 2026-10-01 against the current source, regression coverage, and
release history through 1.0.50. This review does not replace hardware acceptance.

Radio-Oracle is no longer an Android-only app with a hypothetical desktop beta.
It is a shared Kotlin project with Android race-day workflows, a desktop Race
File workflow, desktop packaging through jDeploy, and growing shared race,
import/export, Course Analyzer, Race Series, and validation services. This
roadmap now tracks the work that remains after the initial multiplatform
foundation and desktop race-admin milestones.

This is a forward-looking document. Completed work belongs in release notes and
project history and is summarized here only when needed to explain the current
state. Conditional ideas without an active requirement should be added only
when they are prioritized.

## Current State

The `:shared` Kotlin Multiplatform module is the core portability boundary. It
contains platform-neutral race models, domain enums, SPORTident code and time
helpers, duration and control/punch formatting, file definitions, alias and
control parsing, import validation, result ranking, course evaluation, race
validation, result placement, Race File envelope metadata, CSV row formatting,
template rendering, standard-category parsing and presets, network endpoint
definitions, result-send filtering, Race Series support, and many import/export
helpers.

Android remains the mature race-day platform for USB SPORTident readout,
Bluetooth printing, Android-specific UI, Android Room persistence, Android
resources, and platform permissions. Android has tested mappers between Room
aggregates and shared race models, but Room remains the Android persistence
layer.

Desktop is now an active race-admin and analysis platform. The desktop app uses
file-backed `.rom.json` Race Files, exposes setup/race/results workflows, reads
SPORTident cards from attached READOUT/SI MASTER stations, supports desktop
system printing for finish-ticket text, sends ROBIS live results, provides local
and public result-site workflows, packages through jDeploy, and includes Course
Analyzer, Race Validator, Race Series, and testing tools.

Android and desktop share the Cloudflare publishing engine, split reports
and award exports. See [Cloudflare results display](#cloudflare-results-display)
for the shared website and privacy work. SPORTident
station tools on both platforms include clock inspection/synchronization and
read-only field-station Punch History; the Race Series workflow also includes
explicit competitor matching and reconciliation overrides.

Series validation already runs the shared Race Validator on each member Race
File before cross-race checks. The validator covers category/control consistency,
unused controls, missing SI numbers, duplicate labels/codes, and standard-category
assignment checks. Desktop continuous SPORTident readout already uses a platform
serial-device boundary, with stop handling, idle-timeout continuation, and a
post-read removal guard. Developer station diagnostics already measure response
times and compare system-information settings.

Course tools are grouped under `Setup > Courses`. Course imports and calculated
design application use reviewed candidate/commit flows; Analyzer distinguishes
applied courses from drafts and imported geometry from calculated routes.
Pre-import checkpoints support recovery. General autosave and undo remain future
work. See [`course-workflow-implementation-status.md`](course-workflow-implementation-status.md)
for implementation evidence and its separately recorded acceptance limits.

## Validation Gates

Prefer the repo wrappers for routine local validation:

```shell
just test
just desktop-check
just desktop-package
git diff --check
```

Use focused recipes when the change affects those surfaces:

```shell
just android-test
just android-compile
just android-native-compat-check
just jdeploy-preflight
just jdeploy-smoke
```

Run `android-native-compat-check` against the signed, Firebase-enabled AAB before
an Android release and whenever AGP, the target SDK, Firebase, AndroidX DataStore,
or another packaged native dependency changes. The automated monthly workflow
also builds with nonfunctional CI Firebase metadata, checks the AAB's 16 KB
packaging request and 64-bit ELF alignment, and launches the app on a 16 KB
Android emulator. Its latest passing run must postdate relevant Android
toolchain or native-dependency changes before release. Follow Android's
[16 KB page-size compatibility guidance](https://developer.android.com/guide/practices/page-sizes)
when updating this gate.

The lower-level Gradle tasks still matter when diagnosing failures or validating
a specific layer:

```shell
./gradlew :shared:check :app:testDebugUnitTest :shared:desktopSmokeRun :desktopApp:test
./gradlew :desktopApp:checkRuntime :desktopApp:createDistributable :desktopApp:verifyDesktopDistributable
./gradlew :desktopApp:prepareDesktopJdeployBundle :desktopApp:verifyDesktopJdeployBundle
```

For full jDeploy releases, use the release process documented in
[`desktop-prep.md`](desktop-prep.md). The public user-facing install path is the
jDeploy GitHub release page linked from the README.

## Standards Compatibility

Radio-Oracle must not intentionally drift farther from
[`radio-o-standards`](https://github.com/AROB-CR/radio-o-standards) without a
prior pull request to the standards repository. Follow
[`standards-compatibility-policy.md`](standards-compatibility-policy.md) before
changing ARDF JSON, ARDF XML, IOF mapping, import/export semantics, or
standards-facing race data shapes. The same policy is a required pre-deployment
inspection gate for every Android and desktop release candidate.

### IOF XML 3.0 And Radio Orienteering Extensions

IOF XML 3.0 remains the standards target for orienteering interchange. Keep IOF
core elements schema-valid and semantically plain: starts, finishes, ordinary
controls, course sequences, control positions, lengths, climbs, start lists,
entry lists, and result lists should use the IOF fields defined by the IOF 3.0
schema.

Radio Orienteering concepts that IOF XML does not natively model must not be
encoded by inventing IOF-core elements or overloading IOF fields with unrelated
meaning. This includes finish beacons, spectator beacons, transmitter-specific
roles, exclusion zones around start/finish/transmitters, power levels, antenna
polarization, frequencies, modulation types, transmitter schedules, and similar
radio-specific data.

Use IOF `Extensions` with a Radio Orienteering namespace for those fields. The
planned namespace is:

```xml
xmlns:ro="https://openardf.org/xml/radioorienteering/iof-extensions/1.0"
```

The `openardf.org` domain is used because it is controlled by the project owner,
while the namespace path names the sport vocabulary rather than the OpenARDF
application. `radioorienteering.org` is not project-controlled, and informal
labels such as `radio-o` should be reserved for prose or local shorthand rather
than the namespace identity. The XML prefix should normally be `ro`; the URI is
the stable namespace identifier.

Place extensions on the nearest IOF element that owns the concept:

- `Control/Extensions` for transmitter role, finish beacon, spectator beacon,
  frequency, modulation, polarization, power, schedule, and control-local
  exclusion zones.
- `CourseControl/Extensions` for course-specific requirements for a particular
  appearance of a transmitter/control.
- `Course/Extensions` for course-wide Radio Orienteering rules.
- `RaceCourseData/Extensions` or race-level `Extensions` for race-wide radio
  rules and defaults.

Imports should validate the IOF document first, parse supported IOF core data,
then parse recognized `ro:*` extension elements. Unrecognized but schema-valid
IOF content and unrecognized Radio Orienteering extensions should be shown in
the import preview as unsupported/preserved data rather than silently discarded.
Exports should always remain valid IOF XML 3.0 documents, with Radio
Orienteering extension data treated as optional enhancement data rather than the
primary full-fidelity Radio-Oracle exchange format. Use Race Files for
lossless Radio-Oracle-to-Radio-Oracle interchange.

`radio-o-standards` is a useful reference and interoperability target for this
work, but Radio-Oracle should not adopt its ARDF XML schema verbatim without an
explicit compatibility review. Its current XML examples are valuable because
they keep the document root in the IOF 3.0 namespace and put ARDF-specific data
under IOF `Extensions`; that is the compatibility shape Radio-Oracle should
preserve. Avoid designs that make the ARDF namespace the document root for
normal IOF interchange, because those files would no longer be ordinary IOF XML
3.0 documents.

Before implementing the extension surface, resolve the namespace and vocabulary
relationship deliberately: either consume the external `radio-o-standards`
namespace, map it into the OpenARDF `ro` namespace above, or submit standards
changes that converge the two. The initial Radio-Oracle extension should cover
only fields that map cleanly to the app's domain model and current IOF export
surfaces, such as class sex/age metadata, class-required controls,
control-code-to-radio-alias mapping, beacon/spectator/control roles, and
result-side valid-punch counts. Broader transmitter metadata such as schedules,
frequency, modulation, power, polarization, and exclusion-zone geometry should
remain explicit follow-up vocabulary rather than hidden overloads.

Validation for this work must stay local and reproducible. Use Radio-Oracle's
vendored or configured IOF 3.0 schema first, then validate any supported Radio
Orienteering extension schema as an additional layer. Do not make routine
validation depend on remote GitHub schema URLs. When importing, align ambiguous
terms with Radio-Oracle's model before persisting them; for example, be precise
about spectator controls, `Beacon` versus finish beacons, and `ValidPunches`
versus Radio-Oracle scoring and status rules.

## Active Boundaries

These are deliberate limits in the current app, not necessarily defects.

- Android remains the primary race-day platform for mature USB readout and
  Bluetooth ESC/POS printing.
- Desktop and Android SPORTident tools now cover readout, time synchronization,
  read-only field-station Punch History, owner inspection, and guarded SI-Card8
  owner-name writing. The Android implementation shares the desktop transaction
  ordering, name codec/planner, exact-card preflight, durable interruption
  recovery, and complete two-block readback rules; unit, release, 16 KB, and Moto
  UI gates pass. Moto/Android 15 hardware runs used station 554900 to write
  explicitly approved names to SI-Card8 2450662 and 2450663; fresh recovery
  reads preserved 11 and 1 control punches respectively and showed no unrelated
  byte changes. Both normal in-transaction verification windows expired during
  human-mediated steps, so one further hardware run should prove the automatic
  60-second readback path before calling Android programming fully accepted.
  Card Tools now owns reader insert/remove events continuously while visible,
  preventing maintenance reads from leaking into race processing as Duplicate
  Card dialogs, and uses automatic reading plus prominent on-device prompts.
  Live punch streaming, deeper diagnostics, multi-station coordination, and
  additional configuration writes still require more hardware validation.
- Local results web server exposure should stay loopback/local unless LAN
  exposure is explicitly hardened and selected.
- OCheckList/new-card import remains future work until sample files or schema
  details are available.
- Shared SQL remains deferred; desktop Race Files are still the right storage
  model for the current desktop app.
- Single-race workflows remain the default; Series and championship tools are
  opt-in and additive.
- Course Analyzer still lacks map passability knowledge. It does not know
  out-of-bounds areas, dense vegetation, lakes, uncrossable creeks/rivers,
  cliffs, fences, walls, or other barriers unless those effects are approximated
  by imported route geometry or speed factors. Calculated routes still use
  sampled straight control-to-control legs rather than paths selected from a
  terrain-cost or barrier-aware model.

## Near-Term Roadmap

### Plain English Throughout Both Products

In the next revision of each product, add plain-English explanations to
every section of the **Radio-Oracle Registration** WordPress plugin and the
**Radio-Oracle** desktop and Android apps. Put each explanation where people
make the decision.

- Begin each section with what it helps the user accomplish. For each field
  or choice, explain what to enter or select, when it can be left empty and
  how the software will use it. Define unfamiliar terms in everyday words.
- Explain what happens next in the user's own terms. Show the effect of a
  rule using the current selections. Before a change, say what will be saved,
  who can see it and whether the user can undo it, as applicable.
- Write prompts, warnings and errors in the same language. Say what happened,
  what is still safe and how to proceed. Use the exact names of controls
  people can select. Keep the operator guides consistent with the screens.
- Use **Registration token** for the code that lets Radio-Oracle retrieve
  registrations and, when allowed, open **Organizer Check-in**.
- Check each section with someone unfamiliar with it. They should be able
  to predict the outcome of an action and resolve a warning from the text
  on the screen alone.

#### Explain personal information at check-in

**Implemented in plugin 0.3.1o and desktop 1.0.60o for evaluation.** During
the Gray Owl trial, “Private registrant information” sounded alarming and
gave no reason for an Event Director to need it. Use **Personal information**
throughout both products, including help, messages, guides, screenshots
and trial instructions. Update the [shared terminology](#one-item-one-name)
and both interfaces together.

**WordPress → Authorized Users.** Explain the default before asking the
website administrator to review an Event Director’s access.

> By default, Event Directors can view all the registration information
> your club makes available for their events.
>
> Personal information such as phone numbers, email addresses, vehicle
> descriptions and license plate numbers can help keep participants safe.
> If a participant is overdue, the Event Director can use **Organizer Check-in**
> to look up their phone number and identify their car in the parking lot.
>
> Radio-Oracle keeps these details out of competitor lists, scoring and
> published results.

- Label the checkbox **Include personal information** and show
  **(recommended)** beside it. Explain “Clear this box to let this person
  build competitor lists without access to Organizer Check-in.”
- Include registration access in every Event Director assignment. Keep the
  box checked for new assignments when club settings allow it. Preserve
  existing restrictions. Rename **Club privacy** to **Club-wide access settings**.
  When the club blocks downloads of personal information, explain the
  restriction in place of the usual default.

**Radio-Oracle → Organizer Check-in.** Use the same safety example where
Event Directors look up registrants. If a member has registration access
only, explain that they can still build competitor lists and who can
authorize check-in. Keep one **Registration token** for both tasks.

**Gray Owl acceptance check.** Without coaching, can a new administrator
explain what the checkbox changes for one person and where to change the
setting for the whole club? Can an authorized Event Director find Aster
Owl’s phone number and license plate? Confirm that neither appears in
competitor lists or published results. Verify the
[existing access rules](#wordpress-plugin-and-access) still apply,
including the limits on temporary **Device access**.

#### Make routine decisions automatically and show how to continue

Apply this rule throughout the desktop and Android apps and the WordPress
plugin. Remove prompts the software can answer safely from the available
information. Reuse valid selections.
Ask only for missing information, genuine choices or required approvals.
Explain exceptions where they occur and preserve deliberate user choices.

Keep the task, event or race, current step and next action visible together.
Distinguish a preview from a saved result. Explain why an action is disabled
and how to proceed. When switching products, name the destination, page and
control. When users return, show what is already done and what remains.

- **WordPress.** Reuse valid store mappings and check them against the
  selected product. Ask only about gaps or conflicts that need a decision. After
  copying the Events URL and Registration token, direct the user to Radio-Oracle
  → Setup → Competitors → **Retrieve registrations from WordPress...** →
  **Paste Events URL and Registration token**. For **Organizer Check-in...**, reuse
  that saved Registration token and select **Load check-in**.
- **Radio-Oracle.** During Gray Owl, closing the preview left **Competitors
  (0)** beside **Registrations requiring review (32)**. Neither explained
  how to finish the import. On returning to Competitors with an unfinished
  import, show the event and progress, for example “Gray Owl registration
  lab · 32 race entries downloaded · No competitors added yet.” Offer
  **Resume import** there while the download remains available. Open the
  first unfinished step directly, without another download or a detour
  through individual registrations.
- **Verify recovery.** Leave the preview before **Apply**, switch races
  within the series and return. A first-time Event Director should be able to
  resume without coaching, see the [race matches](#check-race-matches)
  and tell what **Apply** will do. Discard canceled approvals. After
  **Apply**, show the actual outcome and remaining review count. If access
  expires or the session ends, clear the download and explain how to
  reconnect without exposing personal information.

#### Clear results and next steps in every workflow

Use the OpenARDF feedback rules for every new or revised workflow across
desktop, Android and WordPress. Keep the same control names in the product,
its companion software and the operator guide.

- Show **Success** in green, confirm what happened and name the next useful
  action. Show **Failed** in red, give a likely cause and a specific fix.
  When files or private data are involved, explain what changed or remains
  available. Keep sensitive values out of messages.
- Keep results in view, use explicit words, and announce changes to screen
  readers. Clear obsolete results during edits and retries. Keep warnings,
  work in progress, partial results and pending choices distinct.
- Check successful completion, a realistic failure and a successful retry
  in each workflow. Verify readable contrast, visibility with a small window,
  and usability without color. Record remaining gaps during each review.

The first pass covers WordPress registration retrieval, import and
Organizer Check-in on desktop, and registration setup, access, copy and
refresh messages in the plugin. Continue through existing desktop and Android
workflows, starting with file operations, imports, device connections,
readout and results publishing. Include the same checks in other OpenARDF
apps and plugins as each workflow is updated.

#### Gray Owl restart with consistent names

Radio-Oracle Registration **0.3.1e** and the revised desktop build name
both items on every copy and paste button. The automated replay with 0.3.1d
through the local plugin verified 17 orders, 18 participants and 32 race
entries. The two access levels, offline check-in and cleanup also passed.
The Event Director confirmed that one paste populated both fields and **Test
connection** selected Gray Owl. The original confirmation was easy to miss.
The next evaluation adds explicit results and corrective instructions.

**Priority · [Standard Event Director import](gray-owl-director-trial.md#standard-event-director-import).**
Use a fresh Practice series and a WordPress member with registration access
to Gray Owl alone. Start in **Connect Radio-Oracle**, pair once and go
straight to **Retrieve registrations**. Confirm that one event needs no
choice, and that an Event Director returning with a saved personal Registration token
can start in Radio-Oracle. Check that the Event Director can distinguish a preview
from saved results and explain the 19 additions and 13 remaining race entries
without coaching. The desktop still requires initial race matches.

Keep temporary assistant access, check-in and access withdrawal in separate
tests. Verify both one-click copy and manual entry.

- Choose **Copy Events URL and Registration token** in WordPress and
  **Paste Events URL and Registration token** in Radio-Oracle. Pasting
  fills both fields without connecting. On a trusted computer, save once
  and open **Organizer Check-in** without a second paste. Confirm that
  ordinary imports omit check-in details. Check that an assistant and a
  restricted Event Director can import but cannot open check-in.
- **Device access** shows the estimated expiration before issuing and the
  actual expiration afterward. **Renew** replaces only that event’s
  temporary Registration token. Test the effect on another computer using the old token.
  Personal devices follow the dates in **Authorized Users**. Configurable
  temporary durations remain a separate change.
- Verify the page introductions, rule explanations, review counts and
  matching labels with a first-time Event Director before extending this wording
  review to unrelated desktop and Android workflows.

#### One Item, One Name

Give each item exactly one name. Use the same words, spelling and
capitalization everywhere in the WordPress plugin, Radio-Oracle, help,
error messages, screenshots, guides and trial instructions. Keep the name
when the item's state changes. For example, leave **Registration token** on the
field and show **Saved** separately.

Use this shared list when writing or reviewing either product. Look up the
item before naming it. Add new items here with a brief definition. If a
name changes, update both products and their documentation together.

| Name | Meaning |
| --- | --- |
| **Events URL** | The address Radio-Oracle uses to find the WordPress events available to you. |
| **Event Director** | The person responsible for running an event. |
| **Registration token** | The code that lets this computer retrieve registrations and open Organizer Check-in when authorized. |
| **Copy Events URL and Registration token** | Copy both values together in WordPress. |
| **Paste Events URL and Registration token** | Fill both fields in either window in Radio-Oracle. |
| **Show Registration token** | Reveal the Registration token for manual copying. |
| **Test connection** | Check whether Radio-Oracle can reach WordPress and which events it can access. |
| **Event ID** | The identifier WordPress assigns to an event. Radio-Oracle displays its first eight characters. |
| **Resume import** | Continue an unfinished import using the registrations already downloaded for this event. |
| **WordPress race** | The race offered to participants when they register. |
| **Radio-Oracle race** | The race whose competitor list will receive those entries. |
| **Check race matches** | The part of the import preview that shows where each race's entries will go. |
| **Select matching race** | Choose the Radio-Oracle race when more than one match is possible. |
| **Personal information** | Contact and vehicle details, extra map requests and comments available at check-in. |
| **Include personal information** | Allow this Event Director to use Organizer Check-in for their assigned events. |
| **Club-wide access settings** | Control whether Event Directors can download personal information for any event. |

For the next revision, follow the **Events URL** from WordPress through
import and Organizer Check-in. Check that each field label, copy action,
prompt and error uses **Events URL**. If a field accepts other addresses,
explain those options below the field without changing its name.

#### Give Every Item a Visible Name

In the next revision, check every page, tab and dialog in the WordPress
plugin and Radio-Oracle. Apply the same rule to new screens. If someone
might need to find, describe, select, copy or compare an item, give it a
short, meaningful name and display that name beside it.

- Label fields, buttons, links, icons, displayed values, counts, dates,
  statuses and table columns. Identify the event, person or device when
  the same action appears more than once.
- Keep labels visible when fields are filled in or empty. A placeholder,
  tooltip, color or position alone cannot identify an item. Use the visible
  name in the screen reader label as well.
- Follow [One Item, One Name](#one-item-one-name). When someone copies a
  value between products, the labels at both ends must match.
- On **Device access** and **Connect Radio-Oracle**, label the address
  **Events URL** and explain “Radio-Oracle uses this address to find your
  events.” Label the code **Registration token** even
  while its value is hidden. Use those names in Radio-Oracle too.

During the next Gray Owl trial, ask a first-time user to find the **Events
URL** and **Registration token** and enter each in its matching field. They should
be able to follow the names alone, even if the order of the items changes.
Repeat this check for every item the guides ask someone to identify.

#### Explain Each WordPress Page

Put a short explanation directly below the
heading of every page and tab, above the first control. Say why someone
would come here, when to change a setting and what the change affects.
If the page is for looking things up, say so and point to where a problem
can be fixed. Name the person who makes each choice and explain what
others must do afterward. When a setting is optional, say who can skip
it and how they already have the access or information they need.
Apply this rule to new pages too.

Use these introductions as starting points.

- **Getting Started** — Explain how Event Directors build a competitor list.
  Show **Signed in as Website Administrator** without the login name. Explain
  when a website administrator also needs Event Director access. Keep future
  plans separate from available tasks.
- **Registrations** — Check who registered and which races they chose
  before importing competitors. Use **Refresh and compare** to see what
  changed. This preview is read-only. If a course is being interpreted
  incorrectly, check **Event setup**. Correct order details in Ecwid.
- **Organizer** — Look up personal information when you need
  to contact a participant, identify a vehicle or check an extra map
  request. This list is read-only. Correct order details in Ecwid.
- **Event setup** — Tell the plugin which Ecwid product and dates belong
  to this event and how to translate the store's answers into races and
  courses. Check these settings when you copy an event or rename a choice.
  Saving changes how the plugin reads orders without editing them in Ecwid.
- **Store connection** — Connect this site to Ecwid so the plugin can
  read registrations for all your events. Set this up once. Return here
  if the connection fails or Ecwid replaces the store access token.
  Adding an event does not require reconnecting the store.
- **Device access** — As the website administrator, you can give an assistant
  temporary, read-only access to one event without a WordPress account.
  The assistant enters the **Events URL** and temporary **Registration token**
  in the desktop app. Never share your personal Registration token. Revoke the token when the
  work is done. Members with access through **Authorized Users** can use
  **Connect Radio-Oracle**.
- **Authorized Users** — Give a WordPress member access when they become
  an Event Director. Choose which events and details they can see and
  for how long. Update or revoke access when their duties change. Their
  WordPress role stays the same.
- **Connect Radio-Oracle** — Connect your own computer to the events
  an administrator has assigned to you. Pair a new computer here or revoke
  access for one you no longer use. If an event is missing, ask the
  administrator to check **Authorized Users**.

During the next trial, ask a new administrator where they would correct a
renamed course, give a volunteer temporary access or appoint an Event Director.
Check that the introduction lets them predict who or what would change
before they save anything.

### Competitor Count For The Selected Race

Phase 3.2.1 shows the selected race's total beside the **Competitors**
heading on desktop and Android, for example **Competitors (11)**. The
count stays visible while scrolling. Check the following on each platform.

- Count everyone on the current race's competitor list, including manual entries.
  Exclude pending additions until applied. Show **Competitors (0)** for an
  empty race. Update the count when the race or competitor list changes.
- When a search or filter narrows the list, show both counts, for example
  **Showing 3 of 11 competitors**.
- Verify the [Gray Owl trial](gray-owl-director-trial.md) after the first
  Practice import. Switching races should show **4** for 80m, **4** for
  Sprint and **11** for Orienteering. Check that each race in the untouched
  Championship series shows **0**.

### Check race matches

In the Gray Owl trial, **Choose Race File** offered only one choice for
each race. Radio-Oracle already filters by race type. In the next desktop
revision, fill in clear matches automatically on the first download. Show
**Check race matches** above the participant lists, with all three races
together and the following explanation.

> Check which competitor list will receive each race's entries. Radio-Oracle
> has filled in the matches it could identify. Choose a race only where
> asked. Nothing changes until you select **Apply**.

| WordPress race | Race entries | Radio-Oracle race |
| --- | ---: | --- |
| Orienteering | 18 | Orienteering |
| 80m | 7 | 80m |
| Sprint | 7 | Sprint |

- Keep valid links from earlier imports and the Event Director's choices for
  this download. Automatically match a race when exactly one compatible
  race is available and no other WordPress race competes for it. Never
  replace an existing link or assign two races to the same competitor list.
- If several races fit, show **Select matching race** for that row only.
  Suggest a unique name match among compatible races and let the Event Director
  confirm or correct it. For example, 80m and 2m can both be Classic.
  Show the band and ask when the registration data cannot distinguish them.
  A matching name alone cannot make an incompatible race eligible.
- If no race fits, explain what is missing and how to open the right
  series or correct the WordPress setup. Allow the Event Director to leave a
  race out. Keep its entries pending and show the unresolved race separately
  from **Registrations requiring review**. One missing match should never
  look like a problem with every registrant.
- Use **Apply** to confirm all matches and import the proposed changes in
  one step. **Cancel** leaves every competitor list unchanged. Championship
  additions still require individual approval. Use the same names in the
  app, operator guide and trial.

Repeat the [Gray Owl trial](gray-owl-director-trial.md) with an empty
Practice series. Without selecting a race manually, expect
**Apply · 19 new · 0 reviewed** and **7 registrants · 13 race entries**
still to review.
Cancel and reopen to verify the matches and counts without adding anyone.
Also test two Classic races, a missing race and a refresh with existing links.

### Registrations Requiring Review

Phase 3.2.1 adds [Registrations requiring review](wordpress-registration.md#registrations-requiring-review)
to the desktop Competitors heading and the WordPress import window. After **Apply**, the summary links directly to
the remaining people and race entries. Use the following acceptance checks
when repeating the trial.

- Group entries by registrant and show the affected races. Let the Event Director
  filter by race or reason. Separate problems such as a missing SI number
  from routine Championship approvals. Keep unchanged imports out of the list.
- Give each entry a **Review** button. Show what needs attention, what the
  Event Director can do and what will happen next. For a missing SI number, offer
  to enter and validate the number locally, add without a number where
  permitted, or **Leave for later**. Explain how to resolve any issue that
  blocks approval. Show a pending payment separately.
- Make choosing fields and approving a correction visibly distinct. Show
  the race and registrant together, compare current and proposed values,
  and spell out what clearing a field means, such as **Remove club**.
  Beside the selected fields, show **Awaiting approval** and a button
  such as **Approve club removal for Orienteering**. Explain which local
  values will be kept. Offer **Keep local values** and **Leave for later**
  as separate decisions.
- On approval, show **Ready to apply** and update the count immediately.
  Explain that **Apply** saves the approved changes to the Race Files.
  If the Event Director changes the field selection, return that entry to
  **Awaiting approval** and explain why the count changed.
- Reuse the shared import rules. Preview additions and corrections separately
  before **Apply**. **Cancel** leaves the competitor list unchanged. Keep deferred
  entries visible on reopening and refresh, with the same access checks as
  the import. Never write these decisions back to the store.
- In the [Gray Owl trial](gray-owl-director-trial.md), verify that after the
  19 Practice additions the list shows **7 registrants · 13 race entries**
  (3 in 80m, 3 in Sprint and 7 in Orienteering). Pine Owl's two issues count
  once per race. Approving only Aster Owl should preview one new entry.
  Cancel and reopen to verify that all 13 remain available for review.
- In **Before refresh**, with Daisy included and Birch linked, selecting
  Fern's club change alone must leave the preview at one addition and one
  reviewed entry. Approving it for Orienteering raises the reviewed count
  to two. Approving it for 80m and Sprint raises it to four. Preserve
  Fern's local surname and SI card 654321 in all three races.

#### Why this registration requires review

In the Gray Owl trial, the Event Director found both issues for Pine Owl but
could not tell which details triggered the review. In the next revision,
when the Event Director selects **Review**, show the registrant and race above
a prominent **Why this registration requires review** heading. Keep routine
details such as club and course separate. List each issue once, with a
warning icon, a plain-English label and a specific next step. Explain
what blocks approval and which decisions the Event Director can make now.

For **Pine Owl · Sprint**, show both reasons together.

- **SI number is missing.** Enter the number in **SI number for Sprint**.
  You can leave it empty if you plan to assign a card later.
- **Payment is pending.** Check with the organizer before approving this
  entry. If you are still waiting for confirmation, choose **Leave for later**.
  Approving an entry in Radio-Oracle does not change the payment in WordPress.

Repeat the [Gray Owl trial](gray-owl-director-trial.md) with **Sprint**
selected and search for `payment`. Verify that a first-time Event Director can
identify both issues and the next action for each without relying on color.
After **Leave for later**, Pine Owl must remain visible and count as one
pending Sprint entry. The competitor list and all 13 pending race entries
must remain unchanged.

#### Separate Retrieval From Review

In the Phase 3.2.1 trial, both review buttons opened a connection window
before the first download. The revised desktop build separates the two actions.
Verify these behaviors during the repeat trial.

- **Left column under Setup → Competitors** — Replace the review command
  with **Retrieve registrations from WordPress...**. Remove the duplicate
  WordPress command from **Import**. Use this one command to connect,
  download or refresh registrations and preview changes before **Apply**.
- **Right side beside Competitors** — Keep **Registrations requiring review**
  here. Open the outstanding entries from the latest successful download
  immediately, without signing in or fetching again. Show the time of that
  download and keep the list scoped to the authorized event and open series
  or Race File. Clear it on disconnect or loss of access.

| Status | Right-hand button |
| --- | --- |
| No download available | Gray and disabled. Explain how to retrieve registrations. |
| Download checked and nothing pending | Gray and disabled. Show that review is complete. |
| Entries need review | Red and enabled. Include the count in the label, for example **Registrations requiring review (13)**. |

Count outstanding race entries across the series. A person with two warnings
in one race counts once for that race. Update the count after **Apply** or
a successful refresh. **Cancel** and **Leave for later** keep unresolved
entries in the count.

In Gray Owl, verify that the button starts disabled and turns red with
**(13)** after the 19 automatic Practice additions. Opening it should show
seven people across three races. Applying only Aster Owl's addition should
lower the count to **(12)**. Resolving the last entry should disable the
button again.

### Print All Check-In Information

In the next Radio-Oracle release, add **Print all check-in information** to
[Organizer Check-in](wordpress-registration.md#organizer-check-in). Give the
check-in team a complete paper list for the event, even when a search is
active, a single person is expanded or the selected race has fewer entrants.

- Preview every registrant with all available check-in fields, including
  name, race links, SI number or rental status, other equipment requests,
  email, phone, vehicle description, plate, make, model, extra maps and
  notes. Keep people on a shared order distinct and count shared maps once.
- Include the event name, last refresh time, participant and order totals,
  page numbers and a check-in box per person. Repeat headings and wrap long
  notes so no details are cut off. Confirm printing from the preview.
- Require an unlocked, authorized Organizer session, including when using
  an unexpired offline copy. Label every page **Personal information**
  and remind organizers to secure and dispose of copies after the event.
  Keep credentials out of the report and close the preview on lock or expiry.
- Test with 80m selected and the search limited to Aster Owl in the
  [Gray Owl trial](gray-owl-director-trial.md). Verify all **18 participants
  across 17 orders** appear, including separate entries for Aster and Birch.
  Verify that registration-only access cannot preview or print the report.

### Google Play production readiness

Complete these items before applying for production access for `org.openardf.radiooracle`.
Review this checklist monthly and before applying. Update the review date and
open items here. When closing an item, link the build, test result, or dated
Play Console observation that supports it.

**Last reviewed December 7, 2026.** On December 6, Play made 1.0.57 (65)
available to internal testers. The Samsung SM-T220 updated through Play and
launched successfully. The production dashboard still showed unfinished store
setup, zero closed-test opt-ins, and a disabled application. Foldable
continuity, listing screenshots, and an Android 17 transfer to and from a
desktop still need evidence. [Release and Play Console verification](release-verification-1.0.57.md)

- [ ] Adjust orientation handling on foldables. The main activity requests the
  operator's portrait or landscape preference, and its manifest opts into
  restricted resizing. Allow the foldable window to rotate and resize while
  preserving the operator's preference on phones where appropriate.
- [ ] Run the Tier 3 tests on both 1:1 and 4:3 foldable profiles. Rotate,
  fold, unfold, and resize in split-screen during race selection, an unsaved
  competitor edit, and SPORTident readout. Verify that controls stay reachable
  without clipping or letterboxing, text and scroll position survive, and a
  card read is neither lost nor duplicated. Record the build and results.
  [Android Tier 3 tests](https://developer.android.com/docs/quality-guidelines/adaptive-app-quality/tier-3)
- [ ] Test race or series transfer in both directions between a desktop and
  an Android 17 device on the same local network. If direct access to the
  desktop is blocked, evaluate the system device picker. If the picker cannot
  support the workflow and broad access is essential, implement the runtime
  permission and document why it is needed. Google schedules the declaration
  form for June 2027 and enforcement for August 25, 2027. Record the transfer
  result and any applicable declaration. [Android local network access](https://developer.android.com/privacy-and-security/local-network-permission) · [Play declaration timeline](https://support.google.com/googleplay/android-developer/answer/16935362)
- [ ] Complete the listing and verify its screenshots in Play Console. Capture
  two standard phone screenshots and three foldable views from a passing build
  (1:1 unfolded, 4:3 unfolded, and 10:16 folded portrait). Google accepts
  emulator captures. Tier 3 and foldable screenshots are required from April
  2027. [Google Play adaptive quality requirements](https://developer.android.com/blog/posts/google-play-adaptive-quality-standards)
- [ ] Check the production candidate's merged manifest and Play Console policy
  status. The verified 1.0.57 bundle targets API 37 and requests no device
  location, SMS, call-log, or local-network permission. The January 27, 2027
  precise-location declaration does not apply to this build. Recheck if the
  candidate or its dependencies change. [Play location policy](https://support.google.com/googleplay/android-developer/answer/17033915)
- [ ] Review Android vitals for process and bitmap memory ahead of the February
  2027 thresholds. Record the 28-day metrics or that Play has insufficient
  data. The signed 1.0.57 bundle contains 6,647,500 bytes of uncompressed DEX,
  below the 10 MB app threshold for mandatory code optimization. Recheck the
  production candidate in App Bundle Explorer. [Play technical quality requirements](https://support.google.com/googleplay/android-developer/answer/17492799)
- [ ] Complete the closed test shown in Play Console with at least 12 testers
  continuously opted in for 14 days. Record the qualifying dates, tester
  feedback, and Console confirmation that the application is available.

### Post-1.0.53 Development Readiness

- Harden the hosted Android 16 KB emulator lane against transient runner
  readiness failures without weakening the gate. Wait for package and activity
  services before installation, add bounded retries for the observed
  package-service `Broken pipe (32)` and empty-crash-buffer `LOW_MEMORY`
  signatures, and continue to fail repeated or application-attributable exits.
- Track the jDeploy Windows ARM64 bootstrap defect separately from Radio-Oracle
  runtime compatibility. Native Windows ARM64 candidate installation and launch
  pass, while the exact published 1.0.52 bootstrap failed during
  `--jdeploy:update` before app installation. Require an exact newly generated
  published-installer check after a relevant jDeploy change; do not rewrite or
  relabel immutable historical release evidence.
- Preserve the narrow documented warning waivers for missing debug symbols in
  third-party AndroidX DataStore native libraries, Mockito's test-VM
  class-data-sharing notice, and jDeploy's tool-only `shelljs` 0.8, `glob` 7,
  and `inflight` deprecations. Re-evaluate each waiver when its dependency or
  toolchain changes, and never let it hide a new source, build, test, or runtime
  warning.
- Start each new development effort from a clean, synchronized `Development1`
  on a focused `codex/<feature>` branch and merge it through a reviewed PR after
  applicable gates pass. Branch creation alone does not change versions; use
  `1.0.53a` for the first installable post-1.0.53 test build and then follow the
  established iterative-suffix sequence.

### Release Process Simplification

- After the protected `Development1` release flow has completed at least one
  full deployment successfully, evaluate consolidating development and releases
  onto one protected `main` branch with short-lived topic branches. Retain two
  long-lived branches only if the stable-versus-integration distinction still
  provides a concrete operational benefit.
- In the simplified flow, tag the fully tested `main` commit and let GitHub
  Actions publish it. Keep release notes, workflow links, artifact hashes,
  registry verification, and platform acceptance summaries in the GitHub
  Release or immutable release assets instead of adding post-publication
  evidence commits.
- Evaluate GitHub artifact attestations for downloadable packages and immutable
  releases using a draft-first asset upload. Adopt them only after the workflow
  verifies every required GitHub and npm artifact before publication.
- Preserve the current Android, desktop, hardware, architecture, warning, and
  standards-compatibility gates during any branch simplification. Historical
  tags and release-verification records remain immutable evidence and must not
  be rewritten to match the new process.

### Android Native Dependency Maintenance

- Implemented: replaced `firebase-crashlytics-ndk` with ordinary
  `firebase-crashlytics`. Radio-Oracle has no Android JNI/C++ code of its own,
  so Java/Kotlin crash, non-fatal, and ANR reporting remains without carrying
  the native Crashlytics reporter solely for third-party binaries. The
  maintenance gate confirms the runtime dependency graph, packaged `.so`
  inventory, Android regression and release bundle, and 16 KB compatibility.
- Keep the monthly 16 KB emulator smoke workflow and run it on relevant Android
  build or dependency changes. Before a full Android release, require a passing
  run newer than those changes; during each major Android preview cycle, update
  or add a preview-system-image run once a suitable 16 KB image is available.
- Treat the static bundle/ELF check as a release gate, not as a substitute for
  launching the app on a 16 KB device or emulator. Record any skipped device or
  preview validation explicitly in the release verification document.
- The pinned Google 16 KB emulator image can currently report an SDK XML
  reader-version mismatch plus headless-runner display, quick-boot, temporary
  `.ini`, client-configuration, and Netsim shutdown warnings. Waive only those
  hosted-tool messages when the image installs, boots, launches Radio-Oracle,
  and the smoke exits successfully. Recheck the waiver whenever the emulator
  runner, command-line tools, or system image changes.
- Do not treat a hosted-emulator `LOW_MEMORY` process exit as a passing smoke.
  When the crash buffer is empty and the build and static compatibility checks
  passed, retry the unchanged workflow once to distinguish temporary runner
  pressure from an application failure. Classify it as transient only when the
  retry passes every gate; a repeated exit remains blocking and requires
  resource and application diagnostics.

### Android Build-System Modernization

- Implemented: migrated from Android Gradle Plugin 8.13 to an AGP 9 release
  that officially supports compile SDK 37 while preserving JDK 17, the
  existing Android application module, and the shared-code boundary.
- Implemented: replaced the shared module's legacy `com.android.library` plus
  Kotlin Multiplatform Android target with the supported
  `com.android.kotlin.multiplatform.library` plugin. Its Android configuration
  now lives in the KMP target and explicitly retains host-side execution of
  shared tests.
- Implemented: used AGP's built-in Kotlin support in the Android application
  module and updated KSP for that supported path without legacy-API or
  built-in-Kotlin opt-outs.
- Implemented: isolated SortableTableView 2.8.1 as a pinned local AndroidX
  compatibility module and removed `android.enableJetifier`. Preserve the
  upstream package and API until a separate, behavior-focused table replacement
  is justified.
- Validate the migration in stages: Gradle configuration and task discovery;
  shared desktop and Android host tests; Android debug compilation and unit
  tests; release lint, shrinking, signing, and AAB assembly; desktop tests and
  packaging; jDeploy preflight; course-transfer workflows; and the static plus
  emulator 16 KB gates. Treat changed task names as workflow-contract changes,
  updating repo wrappers, CI, and durable documentation together.

### Android Lint Debt

- Keep `just android-release-check` as a blocking release gate. Maintain a
  checked-in exact baseline so new lint errors and warnings fail immediately;
  do not regenerate the baseline merely to make a new finding pass.
- Implemented: retired all 27 dependency/tool availability entries after
  updating them in reviewable compatibility groups. The final Gradle
  availability entry was removed when the wrapper moved to security-patched
  Gradle 9.8.1; the checked-in source-lint baseline is now empty.
- Temporary security waiver: Gradle 9.8.1 still exposes the upstream
  `Configuration.setVisible(boolean)` and Compose Hot Reload
  `HotReloadUsageType` warnings. The upgrade is required because Gradle 9.6.0
  is affected by three high-severity advisories and its patched 9.6.2 backport
  is subscription-only. Remove this exact two-warning waiver when compatible
  AGP, KSP, and Compose tooling is available, and before adopting Gradle 10.
- Review dependency-version availability separately from source lint. Upgrade
  coupled AndroidX, Firebase, Kotlin, and plugin families through the dependency
  maintenance lane instead of mixing them into unrelated lint cleanup.

### Release Automation And Dependency Hygiene

- Review jDeploy and the project's libraries, build tools, runtimes, SDKs, and
  GitHub Actions every two weeks, increasing to weekly during active release
  cycles. Use authoritative release notes and version sources, record candidates
  in [`dependency-update-todo.md`](dependency-update-todo.md), and assess
  compatibility and security impact before opening a narrowly scoped
  maintenance change.
- Keep third-party actions on reviewed immutable commits. The GitHub release
  lane uses the repository's pinned jDeploy dependency plus local preparation
  and publication adapters, avoiding a moving action branch and its hidden
  runtime dependencies while preserving jDeploy metadata and installer assets.
- Treat the first real tagged release through the repository-owned jDeploy
  publisher as a monitored acceptance gate. Verify the preserved `jdeploy`
  metadata assets, versioned installer assets, release notes, package tarball,
  and public install page before considering the new publication path proven.
- Keep all GitHub Actions on maintained Node 24-compatible revisions. Routine
  Linux jobs remain pinned to Ubuntu 24.04, with Ubuntu 26.04 exposed as a
  manual input to the same workflows. The course, Android 16 KB, and jDeploy
  dry-run lanes pass on both images; make adoption of Ubuntu 26 as the default
  an explicit maintenance decision rather than inheriting a moving runner
  label. macOS release builds remain pinned to macOS 26.
- Active: added conservative Renovate monitoring for Gradle, npm, and GitHub
  Actions, grouping coupled Android build-system,
  Kotlin/KSP/Compose, AndroidX, and Firebase/Google updates. It targets
  `Development1`, requires Dependency Dashboard approval, limits pull-request
  volume, and never automerges. The hosted Renovate GitHub App was installed on
  2026-10-01 with access limited to `OpenARDF/Radio-Oracle`; Mend silent mode is
  disabled, and automated pull requests, required repository configuration, and
  onboarding are enabled. Mend's repository base branch is explicitly
  `Development1` because GitHub's default branch remains `main`. Onboarding PR
  #10 was reviewed with the repository's conservative configuration and merged
  to `main`, where Renovate requires its effective repository configuration.
  Mend subsequently reports Renovate as Interactive, and the GitHub App has the
  required read/write access to repository issues and pull requests. Dependency
  Dashboard issue #12 appeared on 2026-10-01. Its first single-update approval
  created PR #14 for Android Emulator Runner 2.38.0; the 16 KB emulator and
  course-workflow gates passed before it merged. All other dashboard candidates
  remain approval-gated; no dependency update is approved merely because
  Renovate reports it.
- Implemented: removed the unused, relocated `kotlin-csv-jvm` Android dependency
  instead of migrating an unnecessary runtime library. The shared `CsvCodec` and
  `EventCsv*` paths remain the production CSV implementation and compatibility
  boundary across Android and desktop.
- Implemented: updated the exactly pinned jDeploy tool from 6.1.3 to 6.1.7 in
  its own maintenance change. Keep local installation explicitly native because
  jDeploy 6.1.5 changed plain `install` to npm-link mode. The update retains
  jDeploy's deprecated `shelljs` 0.8, `glob` 7, and `inflight` tool-only
  transitives, so their narrow zero-vulnerability waiver remains in force.

### Native Desktop Platform Acceptance

- Added: a pinned Windows 2025 x64 workflow builds the jDeploy
  bundle, performs a native installation, verifies the installed application,
  generates and checks representative CSV/JSON/XML exports, opens the sample
  Race File, confirms the process starts, and closes the smoke instance. The
  expanded workflow has passed its first Windows cloud run; retain ARM64
  acceptance when suitable hardware or runners are available.
- Added: a pinned Ubuntu 24.04 x64 workflow performs the same native jDeploy
  installation, representative CSV/JSON/XML exports, sample-file launch, and
  process cleanup under a virtual display. The workflow has passed its first
  Linux x64 cloud run. Keep Linux support explicitly best-effort until x64
  acceptance has repeated across maintenance cycles and ARM64 acceptance is
  available. Its jDeploy desktop association uses
  `application/vnd.openardf.radio-oracle-series` because jDeploy 6.1.7 rejects
  `+` in Linux MIME subtypes; Radio-Oracle retains its existing standards-valid
  `application/vnd.openardf.radio-oracle-series+zip` archive and transfer MIME
  for compatibility.
- Continue macOS ARM64 package and isolated-launch validation, and add x64
  acceptance when suitable hardware or runners are available. A bundle that
  merely contains all six Skiko runtime jars is packaging evidence, not proof
  that each native launcher works.

### Release Hardware Acceptance

- Before substantive Android releases, install the signed candidate on a
  representative physical device and verify launch, Race File transfer,
  SPORTident USB connect/read/disconnect, and Bluetooth finish-ticket printing.
- Before desktop beta releases, retain the existing macOS SPORTident and system
  printer checks and record the device, station, printer, and any waived steps
  in the release verification document. Hardware checks remain explicit manual
  evidence rather than simulated CI passes.

### Cloudflare Results Display

Use [IOF XML Results 1.3.0](https://github.com/mibanescu/iofxmlresults/tree/7028c19d9a91f0f1e193bda2c0e55768b6d54234)
Searchable results as the visual and interaction reference inside each event.
Keep Cloudflare Pages static. Preserve the event index, series navigation,
existing links, publication identity, preliminary and official checks, and
coming-soon pages. Track later plugin changes deliberately. Implement the
presentation independently unless compatible reuse terms are established.

1. **Shared website and privacy.** Generate the same event and series HTML,
   CSS, browser behavior and plugin-compatible `data/public-results.json`
   from shared Kotlin on desktop and Android. Match the header, counts,
   panels, typography, categories, filtering, keyboard-accessible expandable
   splits, awards and phone layout. Keep printable reports separate. Use the
   published list for every file, including JSON, IOF XML, HTML, PDF and CSV.
   Omit contact details, birth years, personal identifiers and SI card numbers
   from public files. Keep organizer exports intact. Only include course
   diagrams when selected and unlocked. Check every file with synthetic
   private values. Preserve unrelated archived events and plan a separate
   review and republication of older files that may contain private data.
2. **Format-specific standings and comparisons.** Keep the organizer's
   places, statuses, awards and ties even while filtering. For **Orienteering
   Classic** and **Orienteering Sprint**, show time behind, prescribed visits,
   repeated controls, cumulative-time toggle and ideal time from the best
   comparable legs including the finish. For **Orienteering Score-O**, show
   points, penalties, net score and actual visit order. For **Radio-O Classic**
   and **Radio-O Foxoring**, show foxes scored and route order. For **Radio-O
   Sprint**, distinguish slow and fast loops, spectator and beacon, including
   a shared transition station and wrong-loop punches. Match the plugin's
   **B** and **Sp** route labels using the actual control roles. Preserve
   stored station labels such as **M** and **S** in the Race File. Support
   mixed events, directed-leg searches and leg-place comparisons within
   each category.
3. **Course and runner diagrams.** Match course placement, symbols, north
   orientation, length and climb. Pair each runner's route with their splits.
   Respect prescribed and free-order sections, radio ideal routes and Score-O
   point values. Preserve results-only publishing and handle missing positions.
4. **Foot formats and scored imports.** Complete the ordered-course workflow
   and distinguish foot Sprint from radio Sprint. Preserve externally scored
   Score-O ResultList places, gross values, penalties, net values, zero and
   missing scores. Match CourseData and preserve recorded visits. Never
   infer missing scores or apply an overtime penalty twice.
5. **Native Score-O.** Implement the [additional foot formats](#additional-foot-orienteering-formats)
   plan for control values, time limits, penalties, ties, repeat visits,
   corrections, printing and both platforms' race-day workflows.

As each format becomes available, compare desktop and Android output with
the reference at desktop, tablet and phone widths. Use anonymized Eno 2m,
Eno Score-O and Gray Owl mixed events plus Foxoring and foot Sprint cases. Check
keyboard and touch behavior, no-script readability, official and preliminary
results, series with upcoming races, privacy and cross-platform republication.
Verify generated files before any staging deployment.

**Implementation and local verification**

- **Phase 1** established one static site generator and a public projection
  for both apps. Review earlier publications separately. Updating one race
  preserves unrelated archived files, including any older personal data.
- **Phase 2** adds category-specific standings, directed searches, leg
  comparisons, repeated visits and radio loop labels. A class filter leaves
  official places and downloads intact. Without scripts, splits remain open.
- **Phase 3** adds shared SVG course and runner diagrams. A missing location
  breaks the adjoining lines. Score-O and free-order foot sections omit
  prescribed lines. Radio-O Classic, Foxoring and Sprint show ideal routes
  even in mixed events. Desktop also offers a PNG download.
  A runner diagram connects punches and makes no GPS or route-choice claim.
- **Phase 4** adds desktop Orienteering creation, foot Sprint categories and
  scored IOF imports. An any-order course in a mixed Orienteering file needs
  an explicit radio name or band hint to use radio presentation. Score-O
  names take precedence. Preserve supplied positions and score components
  and avoid guessing missing radio roles. Review ambiguous imports manually.
- **Phase 5** adds shared individual Score-O scoring, corrections, reports,
  finish tickets, native course editors and Android database migration.
  Use whole points, credit each assigned station once and charge per started
  interval up to the gross score. Select mass or individual starts and
  optionally break points ties by time. See the
  [race-day settings](race-day-workflow.md#set-up-foot-courses-and-score-o).

Run `just cloudflare-reference-check /path/to/iofxmlresults/tests/fixtures/events`
to check the three anonymized XML pairs against the pinned reference data.
The shared tests also generate a six-format local series under
`shared/build/reports/cloudflare/examples/`. The recipe validates imports,
expected totals and class formats. Run the PHP plugin and browser checks
separately when changing either renderer.

Local comparison against 1.3.0 covered 79 results across the six examples
and the three reference events. The plugin accepted each publication and
its matching ResultList. Names and places matched at 390, 768 and 1180
pixels. Checks included touch, keyboard, script-free views, directed-leg
search and comparison, image loading and label overlap. Eno Score-O
retained 4,750 gross points, 226 in penalties and 4,524 net. Gray Owl
retained five ordered classes, three radio Classic classes and one radio
Sprint. A separate four-race series matched the plugin on radio places,
names, status, fox counts, runtime and route labels.

**Production acceptance remains open.** The original static preview matched
all 119 generated files. Phase 7 extends this to authenticated staging
publication, elevation profiles and device handoff. Physical-device and
race-day acceptance are still required.

#### Phases 6 through 10

6. **Protect retained results and select the correct branch.** Share remote
   synchronization across desktop and Android. Start from the selected
   branch's deployed site, preserve unrelated races and series, and keep
   explicit replacement separate. Stop on incomplete retained data or a
   deployment change during preparation. Verify fresh downloads and return
   links on the selected production or preview host. Test stale local copies,
   first publication, preview isolation, failures and retries on both platforms.
7. **Complete the publishing features and rehearse on staging.** Implement
   [secure settings transfer](#cloudflare-settings-transfer) and
   [elevation profiles](#elevation-profiles-in-results-exports) before the
   rehearsal. Publish all six formats and a mixed series from packaged
   desktop and a physical Android device to an isolated Pages project.
   Alternate devices on the same event, from upcoming and preliminary
   through official results and a correction. Check official-result
   eligibility, stable links, unrelated events, downloads and profiles.
   Compare the live pages with the pinned plugin at phone, tablet and
   desktop widths. Record theme differences and test touch, keyboard and
   script-free use.
8. **Verify privacy, replacement and recovery.** Check every public artifact
   for synthetic private values and credentials. Republish with a category
   removed and then results only. Confirm obsolete links, diagrams and
   profiles are gone from the current site. Audit older publications and
   downloads separately and remediate affected archives before sign-off.
   Rehearse interrupted uploads, stale public bytes and manual recovery
   after an accepted deployment. Verify the restored site from fresh
   downloads. A preserved local mirror alone cannot restore a public site.
9. **Complete field acceptance.** Record app versions, devices and results
   for actual SPORTident readout, corrections, finish tickets, printers and
   on-device interaction through publication. Exercise all six formats,
   including foot Sprint A/B, Score-O durations, penalties, ties and repeat
   punches, radio Sprint loops, Sp/B and custom Foxoring labels. Compare
   the tickets, standings, diagrams, profiles and downloads. Resolve any
   discrepancies before authorizing production.
10. **Roll out under supervision.** After phases 6–9 pass, record the last
    known-good deployment and recovery steps. Publish one approved event,
    verify the production links, index, retained events and public files,
    then check a correction from the other platform. Record deployment
    identities, privacy checks and sign-off before routine race-day use.

**Phase 6 implementation and verification.** Both apps now read
the selected branch's deployed snapshot in retain mode. The shared
publisher checks the deployment again just before submitting the new
manifest. It verifies the resulting files at the production host or the
selected preview alias and saves that URL. Both a local replay and a
read-only download of the deployed six-format series and mixed event
retained all 119 public files byte for byte. The preview branch alias
independently passed fresh verification of all 119 files.
Simulated Pages tests cover a nonstandard production branch, preview alias
collisions, incomplete archives, a deployment in progress, a changed
deployment and a fresh retry.

Use one publisher at a time. The final check and deployment are separate
requests. A second device could still submit between them. See the
[race-day publishing guidance](race-day-workflow.md).

**Phase 7 implementation and staging verification.** The packaged macOS
publisher and an Android API 37 emulator alternated publication to the
[isolated staging project](https://openardf-results-staging.pages.dev/).
The six-format series and a separate mixed event passed fresh download
checks. The [rehearsal record](cloudflare-phase7-staging.md) covers
eligibility, correction, retention, exports and comparison with the
pinned WordPress renderer. Keep physical Android camera, LAN and
operator-interface verification open before production acceptance.

Radio course diagrams use applied course geometry, the unlocked ideal
order or the saved route. The publishers keep these separate from runner
punches and preserve the spectator and beacon visits in Sprint. With
complete coordinates alone, the shared renderer labels its route as an
estimate. It minimizes horizontal distance for loops of up to 14 foxes
and uses nearest neighbors for larger loops. An estimate never changes
the Race File, scoring or the saved elevation profile.

**Phase 8 complete — privacy, replacement and recovery.** Both apps check upload
content for publishing credentials and legacy organizer fields. They
compare the previous deployment's file list with the candidate and check
removed URLs as well as current downloads. The [staging rehearsal and
recovery procedure](cloudflare-phase8-recovery.md) covers interrupted
uploads, replacing a mixed event, removing all graphics, rejecting stale
public bytes and verifying all 134 files after a manual restoration.

The cleanup of nine live archive races preserved all 147 standings and
all 147 public paths. On December 26, 2026, the site owner authorized
deletion of the 44 affected historical deployments. The
[post-deletion checks](cloudflare-phase8-recovery.md#historical-deployment-removal)
confirmed that all 4,231 historical URLs returned HTTP 404 with both
ordinary and cache-bypassing requests. The
same sanitized deployment remained active and all 147 files still matched
their verified hashes.

**Phase 9 software rehearsal passed. Physical acceptance remains open.**
The [field rehearsal record](cloudflare-phase9-field-acceptance.md) covers
the packaged macOS app and Android API 37 emulator through publication of
[seven races in six formats](https://phase9-field.openardf-results-staging.pages.dev/2026-07-27-field-acceptance-series/).
Simulated SI-Card8 readouts included separate foot Sprints A and B, two
Score-O durations, a corrected penalty and tie, and a radio Sprint
wrong-loop visit. Finish tickets now use the same category and visit roles
as the public splits. Long PDF summaries preserve the final beacon, and
public IOF files identify the build that produced them.

Before Phase 10, complete the [physical field checklist](cloudflare-phase9-field-acceptance.md#physical-field-checklist)
with a phone, SPORTident cards and reader, both printer paths and the
race-day operators. Keep production acceptance and supervised rollout open.

### Cloudflare Settings Transfer

Both platforms use a shared versioned payload for the project, branch,
account ID, API token and retained-results setting. Desktop reuses the Race
Password check for token access, interface selection and QR generation.
A separate listener serves one encrypted response. A random key in the
private QR code and a fresh receiver challenge authenticate the response.
The token stays masked and Android requires explicit confirmation within
two minutes. Race Files and series archives carry no transfer settings.
Android migrates the preferences to an app-private file excluded from
cloud backup and automatic device transfer. Previously created backups
are outside this change. Tests cover rejected, incomplete, tampered,
replayed, expired and canceled transfers and confirmed replacement.

### Elevation Profiles In Results Exports

Course-inclusive results use the unlocked saved route. The shared renderer
plots distance and elevation in meters on event and series pages, printable
HTML and split PDFs. Desktop HTML and PDF reports use the same projection.
Missing or invalid samples produce an unavailable notice. Free-order
IOF control lists also show that notice until a route is established.
Sampled Sprint routes preserve bends and fast-loop styling in SVG and
PNG diagrams. Results-only
publication omits both profiles and diagrams. CSV, XML and JSON keep their
data formats. The public display document can link to a profile SVG
without disclosing route coordinates or terrain filenames.

### Import And Export Format Guidance

- Extend the CSV and KML/KMZ format guidance pattern to other supported import
  and export formats, including GPX and XML. Place basic information beside each
  corresponding file action on desktop and Android, with expandable details.
- Explain each format's purpose, accepted file types and versions, expected
  structure, required names/identifiers, coordinate and elevation conventions,
  and which data the action imports or exports. Distinguish XML dialects and
  document types, such as IOF CourseData, EntryList, StartList, and ResultList,
  instead of presenting XML as a single interchangeable format.
- Include small examples and explain supported features, omitted data, and
  round-trip limitations. Link to existing starter files, templates, or
  documentation where available.
- Reuse the existing guidance UI and shared metadata wherever practical. Verify
  guidance against the actual importers and exporters, with representative
  fixtures, while preserving file formats, compatibility, import review, and
  protected course-data behavior.

### Manual Control And Course Editing

Manual category control assignments currently define a scoring course, but do
not assemble geographic course data or automatically calculate an ideal route
for a new category. Add coordinate-based entry and editing workflows within
`Setup > Courses` that reach the same accepted course state as an analyzed import;
this work need not wait for the full visual map editor.

- Extend the existing protected `Update Location` workflow to support initial
  coordinate entry within `Controls` for starts, foxes, beacons, finishes, and
  other supported course points. Reuse canonical control identities and
  protected location storage, preserving Race Password protection.
- Add `New Course` with a course-name field and selection of existing controls,
  start, beacon, finish, and any required intermediate points. Permit courses
  to select different starts and finishes. Support building courses after an
  import that supplied only controls, without requiring a KML/XML round trip.
- Extend the existing controls editor for manual control creation and editing,
  including public labels, SI codes, supported point roles, and coordinates.
  Add editing of existing course names, point membership/order where applicable,
  start/finish selection, and category assignments. Preserve stable identities,
  validate duplicate labels/codes and affected references, and review changes
  before acceptance using the existing candidate/commit workflow.
- Provide `Analyze Course`, reusing the import analysis and elevation pipeline
  to calculate ideal order, total horizontal length, total climb, and effective
  length. Use effective length when sufficient elevation data exists; otherwise
  optimize horizontal length and clearly show unavailable climb/effective
  length rather than inventing values.
- Present the course report before `Add Course` accepts the result. Keep the
  candidate temporary until acceptance, and discard it on rejection. Offer
  assignment to existing categories or creation of a same-named category;
  courses left unassigned must remain visible and manageable in Courses.
- Make accepted manual courses available to Course Report, Course Analyzer,
  category assignment, scoring, persistence, and export through the same course
  model as accepted imports. Do not introduce a separate manual-course store
  or route optimizer.
- When shared coordinates or course membership change, identify every affected
  course, invalidate its prior calculations, and provide recalculation. Preserve
  existing restrictions on replacing designs with recorded readouts, and make
  blocked actions explain how to proceed.
- Validate coordinates, required point roles, and location availability before
  analysis. Add parity tests demonstrating that equivalent manual and imported
  inputs produce equivalent routes, metrics, reports, and saved course data,
  including missing elevation, shared-control edits, protected races, and
  cancellation without changing the accepted race.

### Runner Accountability

- Extend the existing In forest and over-limit views with confirmed start,
  return, and retirement/check-in records. Distinguish a scheduled start from a
  confirmed departure, and a result/readout from confirmation that a competitor
  is safely back. Permit return confirmation without a card download and keep
  whereabouts separate from scoring status.
- Show competitors whose return is unconfirmed, elapsed time and overdue state,
  and the evidence/time of the latest confirmation. Support an offline printable
  accountability list and an explicit end-of-race check that everyone is accounted
  for; neither missing readouts nor scheduled starts alone establish whereabouts.
- Preserve an audit trail for manual confirmations/corrections and validate DNS,
  retirement without readout, late downloads, unscheduled starts, and practice
  repeat runs. Start with local race-day operation; coordinated updates from
  multiple operators depend on the later collaboration milestone.

### Crash Recovery And Verified Backups

- Strengthen race-day persistence independently of the long-term general
  autosave/undo work. Make accepted readouts and explicit saves crash-safe with
  atomic replacement and clear success/failure reporting; preserve the last
  known-good Race File or Series archive if a write is interrupted.
- Reuse existing import checkpoints and backup/archive helpers for rotating,
  versioned backups. State which accepted data is durable and when the latest
  recoverable snapshot was taken; preserve protected course data in backups.
- Provide a reviewed restore workflow that validates file/schema integrity,
  identifies the saved event and snapshot time, and preserves the current data
  before replacement. Test interrupted writes, disk-full errors, corrupted
  files, and restoration of readouts, course data, and Series links.
- Establish the local backup/restore foundation near-term; validate wider
  race-day crash and power-loss recovery as a follow-on mid-term acceptance gate.
  Do not describe backups as verified until representative restore checks pass.

## Medium-Term Roadmap

### Race Format And Level Cleanup

- Audit the user-facing event choices and retain only the essential, justified
  set. Review Other, Practice, District, Regional, National, International, and
  legacy format choices for a clear purpose; consolidate redundant choices and
  document the behavior of every retained option.
- Separate course/rule format (such as Classic, Sprint, Foxoring, or traditional
  Orienteering), practice-versus-competition behavior, and competition/award
  scope where these represent different decisions. Choose the smallest useful
  model and consistent desktop/Android labels rather than letting an ambiguous
  level implicitly select unrelated policies.
- Define and test a behavior matrix for setup defaults, required controls,
  validation severity, start/timing handling, repeated card downloads, result
  matching and scoring, course-edit restrictions, awards/eligibility, Series
  participation, printing, and publishing. Preserve useful practice workflows
  and make every retained choice behave logically across those surfaces.
- Use shared policies for these decisions. Explain unsupported combinations
  before accepting them; changing an event choice must preview affected data
  and calculations rather than silently reinterpret existing results.
- Preserve historical Race Files, Android data, Series archives, and interchange
  values through explicit compatibility mappings/migrations. Never reuse stored
  enum values for a different meaning or silently convert unknown legacy choices
  into Practice. Cover old-file import, save/reopen, and export round trips.
- Enable the simplified choices only after the retained combinations have
  platform acceptance coverage; retired choices may remain readable without
  remaining selectable for new events.

### Traditional Orienteering Support

Both apps can set up individual foot events. The shared workflow covers
ordered Classic and Sprint courses, Score-O scoring and static publication.
Complete field acceptance before recommending the workflow for race day.

- Verify race creation, controls, courses, category assignments, entries,
  start lists, SPORTident downloads, finish tickets, splits, places and public
  results on actual devices. Include a race with two Score-O durations.
- Preserve the required course order, including repeated visits to the same
  control and shared controls across different courses. Validate missing,
  out-of-order, duplicate, and extra punches without applying radio-specific
  unordered-fox or Sprint-loop rules.
- Verify sport-appropriate timing, completion/status, ranking, tie handling,
  and assigned-versus-punched start behavior against the applicable event rules.
  Keep existing radio-orienteering scoring unchanged and reuse shared services
  with explicit format policies rather than maintaining a separate evaluator.
- Use conventional control codes and course terminology throughout setup,
  readout, reports, printing, and exports. Remove inappropriate fox, beacon,
  transmitter, band, and schedule requirements from traditional-orienteering
  workflows while preserving ordinary start and finish handling.
- Validate IOF XML 3.0 CourseData, EntryList, StartList, and ResultList interchange
  with representative traditional-orienteering fixtures and external tools.
  Include Livelox export in the compatibility checks as that integration becomes
  available. Preserve course/category relationships and state unsupported data
  clearly during import review.
- Add shared characterization tests and platform acceptance scenarios covering
  setup through save/reopen, real-card readout, corrections, printing, and export.
  Exercise representative club-event data and record field acceptance before
  describing traditional orienteering as supported for race-day use.

#### Additional Foot Orienteering Formats

- Verify individual foot Sprint as an ordered course with its own format
  identifier. Keep Sprint A and Sprint B distinct when one participant runs
  both. Never apply radio Sprint loop, band or transmitter rules to foot Sprint.
- Field-test Score-O with unordered controls, point values, time limits, configurable
  overtime penalties and ties. Test two durations in the same event, mass starts,
  repeat punches and invalid controls. Verify scores through readout, corrections,
  results, print and export on both platforms.
- Evaluate Memory-O, team Score-O, relays, forked courses and chasing starts
  separately. Preserve their registration selections before scoring is available.
- In desktop and Android registration review, compare each requested format
  with the target Race File and the client's supported formats. Warn by race,
  show affected entries and keep unsupported choices pending. Permit supported
  selections from the same entry to proceed independently. Never substitute a
  radio race, discard a foot entry or change a Race File to force a match.
  Retest pending choices after an upgrade without duplicating earlier imports.

### Shared Race Services

- Continue extracting platform-neutral result recalculation glue from Android
  `ResultsProcessor` into shared services where it can be tested once and reused
  by Android, desktop, and Race Series tools.
- Keep competitor identity semantics shared. SI number, bib number, call sign,
  Person ID, full-name formatting, and cross-race matching keys must not drift
  between Android, desktop, and series workflows.
- Move durable Android table ordering helpers toward shared comparators when the
  ordering reflects domain policy rather than Android-only UI behavior.
- Gradually remove remaining Android compatibility alias facades in small,
  compile-proven stages.
- Continue auditing Android legacy import/export processors against shared
  `TextResultExports`, `HtmlResultExports`, `IofXmlExports`, and CSV paths so
  desktop and Android semantics do not diverge.

### Race Validation And Error Recovery

- Extend the existing Race Validator with additional import-mistake,
  suspicious-assignment, and late-workflow-edit cases as concrete gaps are
  identified.
- Prefer source-of-truth repairs over display-only fixes: Setup > Controls owns
  SI-code-to-public-label mapping, Setup > Categories owns assigned controls,
  and downloaded SI readouts remain definitive evidence of visited station
  codes.

### Race Incidents And Adjudication

- Add an organizer-reviewed record of transmitter/station failures, missing or
  misplaced controls, timing incidents, protests, and supporting evidence.
  Identify affected categories, courses, competitors, and time intervals without
  overwriting original readouts or treating every incident as a missing punch.
- Record organizer/jury decisions, their applicable rules, rationale, and time.
  Preview affected results before applying an authorized correction, withdrawal,
  disqualification, or course/category voiding. Available remedies must follow
  the selected event rules; do not automatically exclude legs or adjust times
  simply because a failure occurred.
- Build on existing manual result/status editing and official-publication checks.
  Recalculate accepted changes consistently across places, splits, awards, Series,
  and exports; identify previously sent/published outputs needing replacement.
  Preserve an auditable before/after trail and require review when reopening
  official results.
- Export incident and decision records for event reporting. Validate ambiguous
  evidence, multiple affected competitors, later decision revisions, cancellation,
  and the boundary between punch recovery and wider fairness decisions.

### Create A Course From A Downloaded Result

- Add a reviewed workflow for deriving a course from a selected competitor's
  downloaded SPORTident result/readout. Use the recorded station codes and
  punch sequence as evidence of visited controls, resolving them through the
  Race File's canonical controls and public labels.
- Preview the proposed course and flag unknown station codes, repeated punches,
  missing start/finish information, and controls whose roles or intended course
  membership are uncertain. Let the organizer select the included points and
  confirm start, finish, beacon/spectator handling, and course name. An observed
  visit sequence must not silently become a mandatory order for an unordered
  radio-orienteering course or be treated as proof of the intended course.
- Reuse saved control coordinates when available. A card readout supplies punch
  codes and times, not control locations or the competitor's geographic track;
  report missing locations explicitly and request coordinate entry before
  geographic analysis. Do not infer a traveled route, distance, or climb from
  punch times alone.
- Keep the derived course temporary until accepted, then use the same course
  model, analysis, category-assignment, persistence, protection, and export
  workflows as manual and imported courses. Preserve the source readout and its
  result; creating a course must not silently change scoring or replace an
  existing design. Apply existing restrictions for races with recorded readouts
  and review any subsequent category reassignment or recalculation separately.
- Cover code-to-control matching, duplicate/unknown punches, missing coordinates,
  ordered and unordered courses, protected races, and cancellation in shared
  characterization and parity tests.
- Keep this distinct from station Punch History recovery: course derivation
  creates a course from an existing result, while recovery reconstructs missing
  competitor punches or readouts from station backup records.

### SPORTident And Hardware

- Build a shared, specification-backed SPORTident characterization suite before
  broadening protocol behavior. Cover SI5, SI6, SI6*, SI8, SI9, pCard, tCard,
  SI-Card10/11, and SIAC memory layouts; card-number family boundaries; maximum
  punch counts; card-holder fields; CRC vectors; block ordering; erased and
  zero-filled bytes; and malformed or incomplete reads. Use vendor documentation,
  Config+ Test view, and a licensed reference implementation as private
  behavioral oracles, but do not commit proprietary binaries, restricted
  documentation, or license keys to the public repository. SPORTident confirmed
  in its 24 September 2026 response to ticket T261095 that Radio-Oracle may be
  published as open source and recommended inspecting Config+ serial traffic;
  it also permitted direct use of the Communication library for inspection.
  Validate Test view against a known read-only exchange before making it the
  preferred capture path. Fall back to OS API tracing or packet capture only
  for details Test view and the library do not expose, and record why.
- Audit protocol and model boundaries exposed by those fixtures. In particular,
  verify permanent SI6* numbers above 9,999,999, the intended application limit
  for encoded control codes above 511, tCard's 25 eight-byte records, SIAC owner
  data that extends beyond block 0, and subsecond start/finish/readout semantics.
  Preserve whole-second behavior where event rules require it, but do not
  silently discard available precision before the scoring/export boundary.
- Harden station discovery and remote/coupled-station communication against the
  documented startup and retry cases. Characterize the double-`STX` wakeup
  sequence, legacy base-protocol station detection, and bounded NAK retry/backoff
  on real expendable hardware before changing the currently proven readout path.
- Complete comparative hardware validation using the existing response-timing
  and settings-comparison diagnostics on known-good and suspect download
  stations. Preserve the readout service's existing behavior of allowing flagged
  download-capable stations and blocking clearly non-download modes.
- Extend the existing read-only Punch History download/viewer into a reviewed
  race-recovery workflow. For example, when a competitor's card download lacks
  a punch, inspect the retrieved station's history for the competitor's SI card
  number, station code, and a plausible timestamp within the event. Flag clock
  discrepancies, ambiguous matches, gaps, and duplicates; preview recovered
  punches or readouts and require explicit organizer selection before applying
  anything to a Race File.
- After an accepted recovery, recalculate the affected status, score, splits,
  and placing, refresh derived exports, and mark affected published/sent results
  as needing an update. Preserve the original card download and an auditable
  before/after trail with source station identity, backup-record reference, and
  recovery decision. Cover missing, conflicting, and duplicate records,
  timestamp ambiguity, and cancellation without changing results in tests.
  If backup erase/reset is ever added, keep it as a separate destructive
  maintenance action with explicit confirmation and immediate read-back
  verification.
- Treat live trigger/punch record ingestion as a follow-on to backup recovery.
  Preserve station and card identity, subsecond time, and backup-memory record
  addresses so missed auto-send records can be detected, recovered, deduplicated,
  and audited rather than accepted as an unverified best-effort stream.
- Keep configuration writes beyond the existing clock synchronization behind a
  guarded maintenance phase. A "set attached download box to READOUT" action may
  be added only after the configuration transaction is verified against real
  hardware and has immediate read-back validation.
- Maintain the desktop SPORTident SI Card owner-information inspector and
  programming tool for writing the owner's name to supported cards. Card family
  rules, owner parsing, name preparation, transaction ordering, and verification
  remain shared with Android; Android now has read-only owner inspection, its
  guarded SI-Card8 transport, persistent recovery, and a full-screen Tools hub
  with dedicated Station Maintenance, SI Card Tools, and Punch History screens.
  The first physical Android write and recovery comparison passed without punch
  loss or unrelated byte changes. Complete one automatic in-transaction
  remove/reinsert readback under the new 60-second window before merging this
  work as fully hardware-accepted. Identify supported
  card/station combinations and name encoding/length limits,
  verify the actual write protocol and capacity, then verify the written name
  by reading it back. The desktop SI-Card8 editor previews names using the
  vendor-validated combined limit of 23 name characters and a round-trip-checked
  default-character-set name policy. A privately configured desktop SDK bridge now provides
  an explicit write confirmation, pinned card/station identity, and independent
  read-back verification. Shared Kotlin validates requests, progress ordering,
  and verification results for later Android reuse. See the
  [SI-Card8 programming investigation](sportident-si8-programming.md) for the
  verified boundary and remaining write-protocol questions. Config+ programming
  and read-back have been verified with the available SI-Card8/BSM8 hardware;
  the licensed SDK also reads the station and the SI-Card8's stored owner names
  through native serial transport on macOS. The Mac SDK write transaction has
  passed verification after reconnecting and reinserting the same card, with
  matching names and preserved compared punch values, feedback bytes, and
  reported character set. The locally packaged desktop app has also completed
  an explicitly confirmed write with independent read-back on this hardware.
  Cancellation and persistent recovery reminders are implemented: an incomplete
  attempt requires a fresh read of the same card and explicit acknowledgement;
  recovery checks names without claiming earlier punch preservation. These
  assessment rules are shared for Android reuse.
  A controlled helper stop after SDK write completion, restart, fresh native
  read, and explicit recovery acknowledgement have passed on the Mac hardware.
  A GUI stop test exposed a cancellation cleanup bug; its regression test and
  corrected GUI hardware retest now pass. Stop Verification releases the helper,
  enables a fresh native read, and restores the editor after acknowledgement
  without restarting the app. Physical interruption during writing,
  a supported vendor SDK release, and public product packaging remain unfinished.
  The private Mac prototype now supports a separately installed self-contained
  bridge and normal launch discovery; its runtime and local installation checks
  pass. The archive's license permits product bundling with a properly issued
  key, with a commercial license required for paid products. Public distribution
  still needs supported-release validation and the agreement's compiled-key
  provisioning, rather than the private key file used by the local prototype.
  Continue characterizing preservation of unrelated card data and physical
  interruption behavior. This workflow primarily targets new cards;
  if programming clears existing punches, disclose that consequence before writing.
  Pursue the shared Kotlin replacement using the vendor-confirmed observation
  path: reuse the existing transports, parsers, preparation, and recovery rules;
  consult the PC Programmer's Guide; prefer validated Config+ Test-view output;
  and use the Communication library locally for comparison when necessary.
  Ask SPORTident a focused follow-up if those sources leave a specific protocol
  detail unresolved. A read-only native capture and offline SDK comparison
  harness checks station/card identity, owner names, and control punch count
  using shared production parsers. Synthetic checks pass; broader paired
  hardware captures and richer punch-value/settings comparison remain
  unfinished. A Config+ COM4
  capture now
  identifies the three `0xEA` word writes for one successful `Daisy;Duck;` to
  `Donald;Duck;` SI-Card8 transaction. A separate read confirmed the new name
  and all 11 displayed punches. A shared Kotlin offline planner now reproduces
  those three frames from a validated native card snapshot. A shared offline
  native-read diff reports every changed byte across
  both SI-Card8 blocks. A paired Mac SDK
  12-to-11-byte name write showed `0xEE` padding in the twelfth owner byte and
  no other block changes; the shared planner reproduces that owner-byte pattern
  offline. Replaying the planned frames into the complete before snapshot now
  matches the independent after snapshot byte for byte for that one Mac SDK
  transaction. A shared offline sequence also matches only the three CRC-valid
  `0xEA` replies observed in the Config+ trace, in order, using the connected
  station's code in place of the captured station code. The reply has no proven
  write-success status. A transport-free shared rehearsal
  now gates each planned word on its observed reply, stops without retry on
  missing or unfamiliar replies, and requires whole-card read-back comparison.
  An internal desktop serial adapter passes exact planned frames and first
  replies through that shared sequence and has passed fake-port failure tests.
  The experimental CLI now uses it; the app UI does not.
  An internal same-connection preflight now checks the station, fresh SI-Card8
  block read, card identity, current names, and request before any handoff,
  with fake-port tests. An internal read-back verifier now requires target-card
  removal, a new insertion and complete download, and a two-block comparison;
  an internal desktop transaction composes all three steps and has fake-port
  coverage for success, missing replies/removal, byte mismatch, and cleanup.
  An experimental desktop CLI now wires the transaction for one explicit
  attempt with no retry; the app UI is not wired. The first approved live
  attempt stopped after an unfamiliar first-word reply on station 554900.
  A fresh full-card read showed the first word had changed `Daisy` to partial
  `Donay`, with all 11 punches and non-owner bytes unchanged. An approved SDK
  repair restored `Donald`; its independent read-back confirmed punch values,
  feedback, and character set, and a native read matched the prior known-good
  two-block image exactly. The offline recovery command accepted that fresh
  read and cleared the pending intent. The CLI now records each complete word
  reply without accepting unknown replies as success. A read-only probe found
  code 14 on Mac station 554900, versus code
  10 on the Config+ capture. A second approved Kotlin attempt changed
  `Donald;Duck;` to `Daisy;Duck;` on SI-Card8 2450662. All three actual code-14
  `0xEA` replies matched in order; observed removal/reinsertion led to a fresh
  two-block read that matched the predicted card image byte for byte, preserving
  all 11 punches and every non-owner byte. The native recovery record cleared.
  This validated the first complete direct Kotlin transaction on the Mac
  station; broader station/card compatibility remains open.
  A read-only same-port block-0 recheck matched SI-Card8 2450662 while seated
  on Mac station 554900 and received a negative acknowledgement after removal.
  The internal transaction now requires that match immediately before its
  first owner word, stopping without a write if the card is not confirmed.
  The native transaction now reuses the desktop recovery record: it persists
  intent before the first word, blocks another attempt after uncertain outcomes
  or restart, and clears only after exact two-block native read-back. The
  subsequent controlled one-word interruption is described below.
  The desktop sender now stops before the next owner word if bytes are already
  queued by the serial driver, or if the queue cannot be inspected. Fake-port
  tests verify the stop and persistent recovery record. A read-only Mac check
  observed an empty queue and then SI-Card8 insertion through the nonblocking
  path. The subsequent controlled one-word interruption is described below.
  A read-only command now exercises that exact request's recovery, station,
  fresh-read, name/plan, and seated-card gates without writing. It passed on
  Mac station 554900 and SI-Card8 2450662 with 11 punches and a hypothetical
  `Daisy` / `Duck` to `Donald` / `Duck` request. A later approved Kotlin
  11-to-12-byte write completed that exact change. Its observed removal and
  reinsertion produced a full two-block match; separate fresh before/after
  captures showed only 11 owner-text bytes changed, with all 11 punches and
  every other byte preserved. Both observed 11/12-byte directions now have one
  complete Kotlin hardware transaction on this Mac reader and card.
  The native recovery record now saves complete pre-write blocks and advances
  an attempted-word upper bound atomically before each word. Shared Kotlin can
  assess a fresh raw two-block read against every planned word prefix and list
  byte changes outside the 12 owner bytes. A controlled stop after the first
  acknowledged word changed `Donald` to partial `Daisld` on the spare SI-Card8.
  A fresh read matched exactly the one-word prefix, with all 11 punches and
  other bytes unchanged. After explicit recovery acknowledgement, a separate
  exact Kotlin write restored `Donald`; its fresh read-back and a further
  independent capture matched the original two-block baseline byte for byte.
  A controlled second-word stop on 2026-09-20 produced exactly the two-word
  prefix (`Daisy` / `Duuck`): seven owner bytes changed, all other bytes and
  11 punches unchanged. A separate Kotlin repair and independent final capture
  restored the original `Donald` / `Duck` two-block image byte for byte.
  Fake-port checks cover lost and
  negative/wrong-station replies at every word, and process failure immediately
  after saving each attempted-word count. The shared assessment flags a fresh
  image that exceeds that count or changes non-owner bytes. The
  post-third-word/pre-readback boundary also passed a physical test on
  2026-09-20: the explicit stop command retained a three-word recovery record,
  and a separate fresh read matched exactly the completed three-word prefix
  (`Daisy` / `Duck`), with all 11 punches and all non-owner bytes unchanged.
  After explicit recovery acknowledgement, a separate Kotlin write restored
  `Donald` / `Duck`; a final independent capture matched the original two-block
  baseline byte for byte.
  A read-only Config+ direct read confirmed the VM-attached BSM8 UART1 as
  station 593927, code 10, firmware 657, in SI-card readout mode. With duplicate
  readout enabled, Config+ added a fresh timestamped read of SI-Card8 2450662
  (`Donald` / `Duck`, 11 punches) on 2026-09-20. With both readers handed to the
  Mac, pinned-station Kotlin capture on 593927 matched the 554900 card image
  byte for byte. The first code-10 write stopped safely after word 1 because
  the shared system-info parser misread a BSF7 alternate byte as this BSM8's
  station code. A fresh read matched exactly the one-word prefix. A model-gated
  parser fix and tests restored code 10 in the live diagnostic; separate exact
  Kotlin writes then completed `Daisld` / `Duck` to `Daisy` / `Duck` and back to
  `Donald` / `Duck`, each with fresh readback. A final independent capture
  matched the original two-block image byte for byte, including all 11 punches.
  The pinned-station CLI now selects by unique USB serial and verifies the
  connected station; general multi-download-station UI support remains future
  work.
  The desktop SI Card page now reads names and previews edits without offering
  a write until the Kotlin transaction is proven for all supported names. The
  SDK bridge and .NET runtime are local comparison tools only, excluded from the
  desktop product and checked at packaging. The Kotlin writer remains
  available only through guarded experimental commands. Shared Kotlin plans
  one to seven owner words; separate two-block SDK comparisons matched plans
  for a 10-byte name, a maximum 25-byte owner string, and shortening that
  maximum string back to 12 bytes, with all 11 punches unchanged. However,
  the first direct seven-word Kotlin trial stopped on a second-word negative
  acknowledgement and left that owner word partly corrupted. The recovery
  guard blocked another native write; an exact SDK repair and independent
  native capture restored the pretrial two-block image byte for byte. The real
  direct transaction now rejects unverified lengths by default while offline planning
  remains available. A traced Config+ seven-word write on station 593927 then
  matched every planned Kotlin frame and reply; independent raw readback changed
  only owner bytes and retained the 11 punches. The difference from the failed
  Kotlin trial on station 554900 may lie in serial timing or station behavior;
  the direct transaction now reserves its recovery bound before the word
  sequence, avoiding a disk sync between words while retaining conservative
  fresh-read recovery. An explicitly opted-in Kotlin seven-word `-J` to `-K`
  trial on Mac station 554900 then received all replies. Its separate complete
  read matched the plan byte for byte: only one owner byte changed and all 11
  punches were preserved. A subsequent approved full-length Kotlin trial on
  station 554900 changed the first owner word, then received a second-word NAK.
  A fresh read found only that first word changed (`Donay` /
  `Popandrolopoulos-K`), with all 11 punches intact. An exact local SDK repair
  restored `Penny` / `Popandrolopoulos-K`; a separate native two-block read
  matched the pretrial image byte for byte and cleared recovery. A controlled
  Kotlin trial of the same six-changed-word name transition on station 593927
  then received all seven replies. Fresh in-command and separate two-block
  reads matched the plan exactly: 21 changed owner bytes, no other byte
  changes, and all 11 punches preserved. Both stations identify as BSM8 UART1;
  their station codes differ. The second-word reply-to-write intervals were
  similar on the failed and successful trials, so the observed gap alone does
  not explain the station-554900 NAK. A subsequent Config+ trace on station
  593927 changed all seven owner words on spare card 2450663, including the
  final word from zero to padded terminator; the outgoing frames matched the
  shared Kotlin plan byte for byte. An independent, card-number-guarded Mac
  read matched the planned complete image, retained the card's one punch, and
  found no changes outside the owner field. That vendor result establishes a
  genuine seven-changed-word reference but does not establish Kotlin behavior
  on station 554900. Read-only comparison on macOS found the same model,
  firmware 657, protocol byte 5, SI MASTER mode, 38,400 baud, memory size,
  and similar system-info response time on both stations; their station code
  and several raw system-info bytes differ. A Config+ comparison on 554900
  could not run: Windows listed the reader as COM6 but could not open the
  device after USB reconnect and VM restart. Back on macOS, an explicitly
  approved Kotlin seven-command trial on 554900 added a 200 ms pause after
  each valid word reply. It changed six owner words from `Penny` /
  `Popandrolopoulos` to `Donald` / `Duckandrolopoulos`; all seven replies
  arrived, and both the in-command fresh read and a separate two-block read
  matched the shared plan exactly. All 11 punches and every byte outside the
  owner field were preserved. Pacing is a promising lead, but different
  starting bytes and a USB reconnection prevent attributing the earlier NAK
  to timing alone. The paced path remains an opt-in experimental CLI; repeat
  evidence and compatibility checks before exposing variable-length writes
  in the product. A fresh baseline then matched the first paced result byte
  for byte. The initial reverse command rejected its six-word plan before
  writing because the seven-word trial guard was exact; recovery remained
  empty. A separate, explicitly approved six-word paced mode completed the
  reverse change on 554900. Its six replies, fresh reinsertion readback, and
  separate full-card capture verified the plan, preserved all 11 punches,
  and changed only owner bytes. The two successful paced directions strengthen
  the timing lead but do not yet establish all-reader reliability. A later
  explicitly approved paced three-word Kotlin trial shortened `Penny` /
  `Popandrolopoulos` to `Daisy` / `Duck` on 554900. Fresh in-command and
  separate full-card reads matched the plan; only 10 bytes in the first three
  owner words changed, older owner bytes beyond the new name remained, and
  all 11 punches were preserved. A later short-to-maximum trial changed that
  card from `Daisy` / `Duck` to the 23-character `Penny` /
  `Popandrolopoulos-J` with seven paced word replies. Fresh in-command and
  separate reads matched the plan, preserved all 11 punches, and changed only
  owner bytes. The desktop owner-name page now exposes this guarded Kotlin-only
  path for additional user testing, with a 200 ms post-reply pause, no automatic
  retry, durable recovery, and mandatory fresh complete-card verification.
  It contains no SDK backend choice or punch-loss acceptance. Other reader
  combinations remain experimental. A packaged Mac UI test on station 593927
  then changed spare card 2450662 from the maximum-length final suffix `K` to
  `J`. The dialog showed the exact card and requested names, the product path
  completed fresh two-block verification, preserved all 11 punches and every
  unrelated byte, logged the outcome, and kept a visible verified-result
  banner. The automatic read also shows the punch count without scrolling.
  Shared Kotlin now has an offline raw-baseline restore proposal gated by a
  compatible fresh two-block prefix image. No transport or UI sends it yet.
  Default-character-set Western letters now use a shared, round-trip-checked
  codec derived from the SDK's public conversion method. Separate SDK writes
  and native raw reads confirmed `José` and `Bjørn`; those tests returned the
  spare to `Donald` with all 11 punches intact. The later cross-station trial
  left it with `Donald` / `Duckandrolopoulos`. Other character sets,
  compatibility, and direct variable-length response errors still need
  resolution before making the Kotlin writer a general programming option.
  SPORTident has
  explicitly permitted publication of the independent open-source software and
  inspection through Config+ or the Communication library. That permission does
  not authorize redistribution of its SDK, binaries, keys, or private material.
  SDK read comparison alone does not establish a write protocol.
- Add explicit multi-download-station support so desktop can detect multiple
  connected stations, show their serial numbers/modes/ports, let the user choose
  or assign active stations, and prevent independent readout loops from fighting
  over the same serial device.
- Add a batch readout time-correction tool for common station clock mistakes.
  It should preview affected punches, apply signed offsets only to explicitly
  selected control punches, preserve an auditable before/after trail, and then
  recompute status, score, splits, places, exports, and sent/unsent state.

### Online Registration Through WordPress

Let organizers select a club event, check registration counts, and create or
update competitor lists for one race or several races in a Race Series on
desktop and Android. For the proposed option to set up registration forms
and publish to the club website, see
[Online Event Management](#online-event-management).

#### Implementation Order

Start with the WordPress registration plugin. Both Radio-Oracle clients
will use its API for all registration requests. Limit direct Ecwid API work
to building and verifying the plugin. Skip a standalone Ecwid prototype
and keep Ecwid credentials off race-day devices.

1. **0.1.0 preview, tested locally.** The [WordPress plugin](https://github.com/OpenARDF/Radio-Oracle-Registration)
   reads the [Ecwid Orders API](https://docs.ecwid.com/api-reference/rest-api/orders/search-orders)
   on the server. It provides manual field mapping, a registration preview
   and read-only event access. Ecwid's WordPress shopping cart remains optional.
2. **0.2.0 mapping, merged.** Reusable mappings support foot-only and mixed
   entries. Separate permission for Organizer Check-in protects personal information.
3. **0.3.0 snapshots, merged.** The [v1 contract](https://github.com/OpenARDF/Radio-Oracle-Registration/blob/Development1/docs/api-v1.md)
   defines event access, counts, complete snapshots, registration IDs,
   revisions, payment states and independent warnings per selection.
4. **0.3.1 Gray Owl replay, verified.** Both rental answers can be mapped.
   The isolated WordPress site reproduced all 18 anonymized participants on
   17 zero-dollar orders. All entered a foot course and seven also entered
   both 80m and radio Sprint. The 32 selections include two SI rentals and
   two receiver rentals across the 18 people. Seven people need SI numbers.
   One order is pending. No production orders were changed.
5. **[Individual access](https://github.com/OpenARDF/Radio-Oracle-Registration/pull/5), evaluated in 0.3.1b.** The webmaster assigns
   access to existing WordPress users under **Authorized Users**. Members
   can pair and revoke their own devices in **Connect Radio-Oracle**.
   The original 30-day single-event tokens remain available for volunteers.
6. **[Event Director pairing](https://github.com/OpenARDF/Radio-Oracle-Registration/pull/6), evaluation build 0.3.1c.** The pairing screen and
   registration API use the same event permissions. Members can check
   names and short event IDs before pairing. A member with no available
   event cannot pair. Each new token identifies the desktop menu to use.
7. **[Plugin evaluation 0.3.1o](https://github.com/OpenARDF/Radio-Oracle-Registration/pull/7).**
   The first dashboard trial opened an unrelated event’s registrations
   before explaining how to build a competitor list. **Getting Started**
   now opens first. The second attempt showed that “No access” could
   sound like a website restriction. **Getting Started with Radio-Oracle**
   now shows the website role without a confusing login name. The next
   attempt exposed an unnecessary access choice. **Authorized Users**
   now includes registrations for each assigned Event Director, whether
   or not they connect a computer. New Event Directors receive access to
   all mapped information for their assigned events by default. A website
   administrator can restrict one person or use **Club-wide access settings →
   Block downloads of personal information** for everyone. A store
   administrator can omit questions in Ecwid to avoid collecting answers.
   The welcome distinguishes current features from
   [Online Event Management](#online-event-management).
   Opening the page reads no orders. Event pages remember an explicit selection
   between event tabs and use a single event automatically. The plugin
   suggests an editable device name, explains how to reuse a saved
   Registration token and shows why a registration needs review. In Gray Owl, Pine Owl's pending payment and missing SI number
   count as one registration in WordPress. Radio-Oracle reviews race entries
   separately. The revised instructions explain who grants access, what each
   person needs and which settings can cancel temporary tokens.
   **One Registration token per computer** now supports import and authorized
   Organizer Check-in in desktop 1.0.60n. The Gray Owl replay used one pairing
   for both tasks. A desktop test verified reuse through the password manager
   and reopening the offline copy. Keep valid pairings from 0.3.1n.
   Computers paired before 0.3.1n need a new pairing.
   **Plugin 0.3.1o** puts the navigation under the current page title on
   every screen, including Getting Started. The selected event follows
   the administrator through Authorized Users. Both products now
   [explain personal information at check-in](#explain-personal-information-at-check-in).
   Next, repeat
   the [independent first-use test](gray-owl-director-trial.md#independent-first-use-test)
   from the WordPress dashboard. Record the first point of uncertainty,
   then check the Event Director’s first and repeat imports.
8. **Next plugin revision · Simplify event setup and device access.** Apply feedback from
   the [Gray Owl Event Director trial](gray-owl-director-trial.md).
   - [Make routine decisions automatically and show how to continue](#make-routine-decisions-automatically-and-show-how-to-continue)
     across the plugin, including the switch to Radio-Oracle.
   - **[Give every item a visible name](#give-every-item-a-visible-name).**
     Check **Getting Started**, all five settings tabs, **Authorized Users** and **Connect Radio-Oracle**,
     including the information displayed after an action.
   - **[Explain each WordPress page](#explain-each-wordpress-page).** Give
     each page and tab its own introduction. On **Device access**, also
     explain “A token works like a temporary password. It lets Radio-Oracle
     read registrations without changing them.”
     - Explain that **Device access** gives an assistant read-only access to
       one event for building competitor lists. Personal information
       stays out of the download. Never share a personal **Registration token**.
     - Use the [copy and paste buttons](#one-item-one-name) first. For manual
       entry, paste the **Events URL**, select **Show Registration token**
       and paste the value into **Registration token**. WordPress can only
       display it before leaving the page.
     - Before replacing or revoking a temporary token, name the event.
       Explain that every device using that token will lose access on its
       next request. Existing competitor lists will stay in Radio-Oracle.
   - **Choose when a temporary token expires.** Under **Device access**,
     let the webmaster choose **30 days** (default), **60 days**, **90 days**,
     **180 days** or **a specific end date** when issuing a **Registration token**
     for one event. For a championship with months of advance
     registration, the webmaster can choose the last day the team needs
     access. Show the exact expiration date, time and WordPress site time
     zone before issuing the token and while it is active. A chosen end
     date includes that entire local day.
     - Keep existing tokens on their original schedules. Preserve the
       restriction on personal information and immediate revocation. Leave
       **Authorized Users** and its **No expiration** option unchanged.
     - Test every preset and a custom date. Verify that a 90-day **Registration token**
       still works after 30 days, excludes personal information and stops
       working at expiration or earlier revocation.
   - **Translate choices** should explain each rule in
     [plain English](#plain-english-throughout-both-products) as the
     webmaster edits it. For example, “When someone chooses **Tan~Expert**
     under **Orienteering**, the plugin lists them for the **Orienteering**
     race and records **Tan** as their requested course.” Verify that
     changing **Course override** changes the explanation before saving.
   - **Explain each field where it appears.** Add a short explanation
     beneath each setup field covering what to enter, how Radio-Oracle
     uses it and when it can be left empty. Use an example from the store
     where helpful. For **Participant name**, explain that the store's
     `Name` field identifies the entrant. One purchaser may register
     several people.
   - **Use consistent wording for missing information.** Under **Personal
     information**, display “These are optional participant details. Only
     website administrators and authorized Event Directors can view them.
     Leave unused fields empty.”
     - **Empty (Unused)** is the light-gray placeholder for a mapping with
       no store field selected. Hide it when the webmaster enters a label.
       Never save the placeholder as a field name.
     - **Not provided** means the field is mapped and this participant
       supplied no answer. Preserve explicit answers such as zero extra maps.
     - **Not found** means the mapped field appeared in none of the
       retrieved orders. Prompt the webmaster to check the store label
       and whether anyone used the option.
   - **Set common mappings once per store.** Let the webmaster designate a
     saved mapping as the store default. **New event** should automatically
     copy mappings for participants, clubs, categories, personal information
     and equipment rentals, including rental answers. Keep the
     event name, product IDs, dates, races and courses specific to each event.
     Put inherited settings under a collapsed **Review or customize store
     mappings** section.
     Event overrides must leave the default unchanged. Changing the default
     must leave saved events intact.
   - **Validate mappings** before registration opens. In **Event setup**,
     compare inherited and edited mappings with each selected Ecwid
     product's current field labels and available answers, including choices
     nobody has selected. Use [Get product](https://docs.ecwid.com/api-reference/rest-api/products/get-product)
     through WordPress with the additional read-only `read_catalog` permission.
     - Show exact matches, possible wording changes, missing fields or
       answers, and new unmapped options beside the affected rules. Show
       the saved wording alongside suggested replacements. Let the webmaster
       accept a suggestion or choose another match, then preview and save
       the draft. Never silently replace a mapping.
     - Keep checking incoming orders for later changes. Distinguish a field
       missing from the product from one absent in orders so far. If catalog
       access is unavailable, explain that only orders were checked and
       keep **Find fields in orders** available.
     - Test a cloned Gray Owl product with no orders. Rename one rental
       answer, remove a field and add a new choice. Verify that all three
       changes are flagged and that the original event stays unchanged.
   - **Make equipment rentals configurable.** Let the webmaster use
     **+ Add equipment** to name an item such as a bicycle or canoe, select
     its store field, map the answers for requesting and declining a rental,
     and choose whether to show it to organizers. Support checkboxes that
     omit a negative answer. Flag unfamiliar answers for review. Inherit
     equipment definitions from the store and let each event enable,
     disable or add items. Keep the existing SI card and receiver mappings
     working, including SI card checks for timing and scoring.
   - Show authorized organizers each participant's requests and a total
     for each equipment type in WordPress and Radio-Oracle check-in. Count
     each request once even if the person enters several races. Keep
     custom rentals out of scoring, public results and competitor lists.
   - Verify with a second Gray Owl draft that the common fields appear
     without **Apply to draft** and that overriding one field leaves both
     the original event and the store default unchanged. In a test fixture,
     give one three-race entrant a bicycle rental. Expect one bicycle,
     two SI cards and two receivers in the organizer totals.

#### Radio-Oracle Client Milestones

Desktop 1.0.60o [explains personal information at
check-in](#explain-personal-information-at-check-in) in registration import,
**Organizer Check-in**, offline copy notices, access errors and the operator
guide. A registration-only response confirms that competitor lists remain
available. A rejected token requires a separate check of event access.
Verify the guidance in the independent Gray Owl trial.

Apply the [plain-English guidance](#plain-english-throughout-both-products) to the
whole app. For example, explain the effect of **Apply** using the current
race level and counts. The Gray Owl Practice example would read “Choose
**Apply** to add 19 race entries. The other 13 need your review.” Link
that count to [Registrations requiring review](#registrations-requiring-review).
For a Championship, tell the operator “Select each competitor you want to
add, then choose **Apply**.”

1. **Desktop import, verified in the Gray Owl lab.** Use the
   [desktop import guide](wordpress-registration.md) to connect with a
   **Registration token**, preview registrations and map selections to existing
   Race Files. Phase 1 required approval for each addition. Unsupported selections
   stay visible. Each imported competitor retains a registration ID within
   that race. The lab produced seven competitors in each radio race and 18
   in a prepared foot Race File. All 32 links survived offline reopening.
   A repeat import proposed no duplicates. Tests cover denied access and
   incomplete responses. See [Traditional Orienteering Support](#traditional-orienteering-support).
2. **Desktop reconciliation and polling, verified in the Gray Owl lab.**
   [Review changes](wordpress-registration.md#refresh-and-review-changes)
   on demand or check every 1, 5, 15 or 30 minutes while the race stays
   open. Refresh never edits competitors. Apply the batch to add clean
   Practice registrations without individual approval. Open Practice
   categories need no gender selection. All other race levels require
   approval for each new competitor. Approve individual corrections
   and confirm possible replacement lines on the same order. Retain
   competitors on missing entries, dropped selections, cancellations and
   refunds. Protect local edits, assigned cards, categories, starts and results.
   The lab compared a simulated earlier list with a live read through the
   plugin. Practice included 19 of 32 race entries without individual
   approval. Championships included zero. One late entrant, one replacement
   and a club correction in three races produced 32 entries and no
   further changes on repeat review.
   Separate local simulations covered cancellations, partial refunds and
   missing entries without changing the store.
3. **Desktop organizer check-in, verified in the Gray Owl lab.**
   [Organizer Check-in](wordpress-registration.md#organizer-check-in)
   uses a separate read for searchable contact, vehicle, extra map
   and note fields. The live replay matched all 18 registrations on 17
   orders to 32 race entries. Registration-only access was denied. A simulated phone
   correction refreshed from WordPress and survived encrypted offline
   reopening. The temporary copy and grants were removed.
   - **Phase 3.1 · Individual WordPress access, verified in the lab.** A
     subscriber kept the same site role. That build required separate
     pairings for import and check-in. [Choosing Gray Owl](wordpress-registration.md#connect)
     from three authorized events reproduced 18 participants and 32 race
     links. The lab verified narrower series access, denial, suspension,
     individual revocation and account removal. Refreshes remain pinned to
     the chosen event.
   - **Phase 3.2 · Guided [Gray Owl Event Director trial](gray-owl-director-trial.md)
     completed locally.** One operator followed the checklist with separate
     webmaster and Subscriber accounts. The Event Director could build and update
     competitor lists without store credentials. See the [trial results and
     remaining tests](#gray-owl-event-director-trial-results). Independent use and
     hosted operation still need verification.
   - **Phase 3.2.1 · Registration import usability, verified in the local
     development-store replay.** The plugin and its read-only feed stay
     unchanged. A new Event Director still needs to repeat the trial without coaching.
     1. After applying an import, show additions and remaining entries
        by race. Link directly to [Registrations requiring review](#registrations-requiring-review)
        here and from Competitors. Group by person and explain how to fix
        each issue or leave it for later.
     2. Preview the effects of accepting corrections or keeping local
        values. Offer one decision for matching corrections across named
        races only when it preserves race-specific edits. Keep Championship
        additions subject to individual approval.
     3. Show the [selected race's competitor count](#competitor-count-for-the-selected-race)
        on desktop and Android. Keep the import itself on desktop until Phase 4.
     4. The anonymized Gray Owl replay verified 19 Practice additions,
        13 entries for seven people awaiting review, zero automatic
        Championship additions and a repeat refresh with no duplicates.
        The three matching club corrections preserved local names and cards.

     The revised desktop build [separates retrieval from review](#separate-retrieval-from-review)
     and shows the outstanding race entry count on the review button.
     In the next revision, [fill in clear race matches automatically](#check-race-matches),
     let the Event Director [resume an unfinished import](#make-routine-decisions-automatically-and-show-how-to-continue)
     and [explain each reason for review](#why-this-registration-requires-review).
     Follow with clearer device pairing and access recovery, organizer
     printing, and the plugin's inherited mappings, validation and
     configurable rentals.
     Repeat the trial on private staging before club use.
   - **Phase 3.3 · Traditional orienteering registrations.** Align the
     plugin and shared importer with the newer race editor and scoring
     support. Test two foot Sprint selections at Lake Crabtree and the
     two-hour and four-hour Eno River Score-O options. Distinguish radio
     Sprint, foot Sprint and Score-O by mapped format and category.
     Keep unsupported selections such as Memory-O visible for review and
     rerun Gray Owl as the mixed-event regression.
4. **Phase 4 · Android.** Reuse the shared snapshot, identity, validation, import,
   check-in search and shared-order map rules. Verify Race File transfers,
   device-specific credential storage and organizer cache cleanup.
5. **Phase 5 · Club staging trial.** With BOK approval, verify HTTPS, event scope,
   actual field mappings and count reconciliation on a controlled site.
   Use a separate BOK read-only app and reconcile counts with the club.
6. **Phase 6 · Production readiness.** Have the club sign off on access,
   support and cleanup procedures. Rehearse rollback, verify the install
   and upgrade packages and document how to run a race without network
   access before any production deployment.

<a id="gray-owl-director-trial-results"></a>

#### Gray Owl Event Director Trial Results

The guided trial used Radio-Oracle Desktop **1.0.60g**, Radio-Oracle
Registration **0.3.1c**, WordPress **7.2** and Ecwid Shopping Cart **7.0.11**.
The private local site used OpenARDF's Ecwid development store and anonymized
registrations. The Store page stayed in draft. The cart used the store
number and only the registration plugin needed the order credential.
Choosing an event completed the requested connection test, registration retrieval
or check-in. A connection test read no participant records. No live BOK
orders or payments were involved.

**17 orders represented 18 people and 32 race entries.** Two people shared
an order. Everyone entered Orienteering and seven also entered both radio
races. The last column shows the separate, fully reviewed series.

| Race | Added on first Practice import | Held for review | Fully reviewed |
| --- | ---: | ---: | ---: |
| 80m Classic | 4 | 3 | 7 |
| Radio Sprint | 4 | 3 | 7 |
| Orienteering | 11 | 7 | 18 |
| **Total entries** | **19** | **13** | **32** |

- **Approval.** Practice included clean entries automatically on **Apply**.
  Open required no gender selection. Seven people lacked SI numbers and one
  also had payment pending. Championship proposed zero automatic additions.
  Approving one entry and cancelling left all three Championship lists empty.
- **Refresh.** Radio-Oracle remembered the three race matches. In a separate
  exercise, one late entry brought the total from 31 to 32. Relinking a
  replacement kept the competitor's ID. Three club corrections preserved
  the local SI assignment. After the operator restored a manually edited
  surname, all 32 entries matched the reference apart from locally assigned
  IDs. Another refresh proposed no changes or duplicates.
- **Personal information.** In the original trial, registration-only
  access could not open Organizer Check-in. Authorized access showed all 18 people. Vehicle lookup worked
  online and after locking and reopening the encrypted offline copy. The
  operator deleted that copy and verified it could no longer be opened.
- **Access changes.** Restricting access reduced three events to one.
  In the original trial, suspension blocked both tasks on the next request. The open check-in list
  remained visible until refresh, then cleared. Restoring access allowed the
  same computer to connect again. Revocation blocked both tasks and removed the pairing
  menu. Saved competitors were still available after disconnecting and
  signing out.

**Before repeating the trial**

1. Check whether a new Event Director can use the [competitor count](#competitor-count-for-the-selected-race)
   and [registrations requiring review](#registrations-requiring-review)
   to explain the 13 remaining entries, review one and cancel, then approve
   a correction across named races. Explain store mappings in
   [plain English](#plain-english-throughout-both-products).
2. Explain how both windows reuse one Registration token. Show how to replace a lost token
   and retire the old one. Display the full expiration date, local time
   and time remaining. Add [printing for authorized organizers](#print-all-check-in-information).
3. Have a webmaster and a new Event Director start without preassigned access
   and use the five sample series without coaching. Test token replacement,
   natural expiration and a computer disconnected from the network. Verify
   what stays available offline and what clears on reconnection. Record
   where help was needed and add regression tests for fixes.
4. Repeat on a **separate private OpenARDF WordPress staging site** using
   only the development store. Verify HTTPS, sign-in, protected requests,
   cache behavior, field mappings and revocation. Keep the storefront and
   checkout closed to visitors. A BOK trial still requires club approval.

#### Ecwid Development Store

On December 21, 2026, Ecwid approved OpenARDF's **BOK Test Store** for
testing only. It is separate from the club's production store.

- The complimentary Business plan runs through **June 20, 2027**. A reminder
  is set for **May 20, 2027** to request renewal and repeat verification
  with Ecwid API Support.
- The **Radio-Oracle** custom app is installed in Ecwid. After reinstalling
  it with only `read_orders` selected, we verified that Ecwid also grants
  [`read_store_profile`](https://github.com/Ecwid/ecwid-api-docs/blob/master/includes/_authentication.md#access-scopes)
  automatically. Neither permission allows writes.
- The standalone storefront has sample products and manual payment enabled.
  Use fictitious orders without collecting money or copying customer records.
  Four zero-dollar orders returned five participants, four radio competitors,
  three selections each for 80m and radio Sprint, and one missing SI number
  through the local plugin. Keep this small case alongside the mixed
  orienteering and Gray Owl fixtures for regression testing.

#### WordPress Plugin And Access

- A new WordPress account starts without registration access. When the
  administrator assigns an Event Director, include registration access for
  the approved events and dates. Use existing WordPress identities
  and plugin capabilities without changing a member's site role. Keep store
  configuration, access administration and participant access separate.
  For **Authorized Users**, offer a one-year default with an explicit end
  date or no expiration. Temporary **Device access** tokens always expire.
- Let each member pair and revoke personal devices. Recheck site membership,
  permissions, event scope, suspension and expiration on every read.
  Under **Club-wide access settings**, explain that blocking downloads of
  personal information pauses check-in for all members. Allowing downloads
  again restores only still-valid authorizations. Keep the website
  administrator’s preview available and explain offline limits.
  Report current permissions in each catalog. Both `registration` and
  `organizer` allow import. Only `organizer` also permits Organizer Check-in.
  Reject a missing or unknown level before offering events or saving a token.
  Temporary Device access is always limited to registrations for one event.
  A series groups WordPress events and each event can include several races.
- Retain the selected event by ID for imports and polling. Never fall back to
  another event when access changes. Limit offline organizer copies to the
  earlier of 24 hours and the known access deadline. Disconnected devices
  cannot discover early revocation until the next online check.
- Keep the Ecwid token on the server. The [order permission](https://docs.ecwid.com/develop-apps/app-settings)
  covers the whole store. Filter by authorized event before returning any
  counts or entries. Exclude unrelated purchases and waiver signatures.
  Check both the member’s permission and club policy before allowing
  Organizer Check-in to retrieve personal information.
- Support sites where [Wordfence disables WordPress application passwords](https://www.wordfence.com/help/firewall/brute-force/).
  Pair devices over HTTPS without changing site security settings. The
  administrator sets the date range. Event Directors can revoke their devices in
  WordPress and disconnect the saved **Registration token** in Radio-Oracle.
- Save the **Events URL** and offer to keep the **Registration token** in
  the operating system's secure storage. Keep credentials out of Race Files,
  Race Series archives, logs, and diagnostics.

<a id="private-registrant-information"></a>

#### Personal Information

- Let the webmaster map optional participant email, phone, vehicle plate,
  make, model, extra maps and comments in the plugin. Preserve free text
  as entered and distinguish a missing map count from zero. Keep these
  fields in a separate event-scoped response keyed by registration ID.
  Keep these answers out of ordinary imports, including those by Event Directors.
- Desktop shows personal information for one person at a time.
  Group by order before totaling extra maps. Confirm shared quantities and
  conflicting answers.
  Keep check-in independent from registration polling. The optional local
  copy requires the same **Registration token**, expires within 24 hours and supports
  immediate purge. WordPress denial clears the matching copy. Offline
  revocation takes effect on the next online check or local expiration.
- Keep logistics independent of race eligibility, scoring and results.
  Limit printing to the [organizer check-in report](#print-all-check-in-information).
  Exclude personal information from competitor lists, public results,
  other printouts, exports, transferable race archives, diagnostics and logs.
  At event end, purge each offline copy and revoke access that is no longer needed.

#### Registration Mapping And Refresh

- In the plugin, associate each event with its Ecwid product IDs and
  registration window. Filter by order placement time and inspect each line
  item. Include all product variations even when their SKUs differ. Continue
  checking for later corrections and refunds after registration closes.
- Let the store administrator and organizer choose observed product fields
  and choice values or enter labels before any orders exist. Save reusable
  mapping templates with event-specific overrides. Exclude orders, identifiers,
  credentials and personal details from templates. Detect renamed fields and
  unknown choices. Show a preview and require review before applying changes.
- Map participant fields to [competitor fields](competitor-csv.md). Support
  split and full names. Flag ambiguous names, groups, duplicate SI numbers,
  missing cards and rental conflicts. Keep receiver and SI rentals separate.
- Distinguish the race instance, format, physical course and competitor category.
  Several categories can share a course. Translate a store choice into one or
  more selections without inferring discipline from a label such as Sprint.
  Keep foot-only competitors in the competitor list. Count people separately from
  selections and include format warnings in the preview and API. Let the local
  operator confirm target races and categories before applying any changes.
- Report orders, registration entries, identifiable participants, and
  per-race selections separately. Show payment status alongside each entry
  so the organizer can review pending payments and annual-pass entries.
- Support manual refresh and optional polling at a configurable interval while
  Radio-Oracle is running. Show the last successful refresh and keep the local
  competitor list usable offline. A failed or incomplete refresh must never
  trigger removals.
- Reuse the existing import review workflow. Include clean Practice additions
  automatically when the operator applies the batch. Require individual
  approval for other additions and all corrections. Show cancellations
  and refunds for review. Link each registration to its target races
  using a stable registration identifier separate from the Person ID.
  Repeating an import must not duplicate competitors in any race.
  Preserve local entries, race-day corrections, assigned SI cards, drawn
  starts, and results.
- Share race mapping, validation, and reconciliation rules across desktop
  and Android. Keep storefront-specific field handling in the plugin.

#### Backwoods Orienteering Klub (BOK) Proof Of Concept

Use public forms as models for synthetic products. Keep the production store
read-only and leave out waivers, vehicles and companion names.

- [Gray Owl](https://backwoodsok.org/store/Gray-Owl-Radio-O-%26-Expert-Orienteering-December-12-2026-p879927345)
  uses separate color-course and radio choices. Test foot-only, radio-only
  and combined entries with distinct SI and receiver rental labels.
- [Lake Crabtree](https://backwoodsok.org/lake-crabtree-open-sprints-june-7-2026)
  offered one or both foot Sprints and a separate Memory-O challenge.
- [Eno River Score-O](https://backwoodsok.org/store/Eno-River-Fews-Ford-Score-O-December-6-2026-p880200829)
  uses a course selector and offers two-hour and four-hour events. Preserve
  the duration and flag unsupported scoring without losing the registration.

The club's Ecwid administration screens provided these counts. Use synthetic
orders to reproduce them without storing personal data in the repository.
Count race selections before applying payment or check-in rules.

| Event | Orders | Entries | Expected Radio-O selections |
| --- | ---: | ---: | --- |
| Eno River, December 5, 2026 | 7 | 9 | 9 for 2m, including 3 with a receiver rental SKU |
| Gray Owl, December 12, 2026 | 17 | 18 | 7 entries selected both 80m and Sprint, yielding 7 competitors in each race |

- Exclude the 13 orders from June 2024 that the same Eno River product
  filter returned. At Gray Owl, flag the three missing SI numbers among the
  six Radio-O entries that specified their own cards.
- Test orders with multiple entries and unrelated purchases, repeat imports,
  pending payments, partial refunds, and incomplete responses. Verify that
  access ends on expiry or revocation and that a token issued for one event
  cannot retrieve registrations for another event.
- BOK confirmed that it uses the [Business plan](https://support.ecwid.com/hc/en-us/articles/207100729-Ecwid-plans-and-features),
  which includes REST API access. Before a live trial, obtain club approval
  and have the store owner configure a separate read-only app. Verify the
  installed permissions and compare the order item identifiers, options,
  variations, and counts retrieved through the plugin with BOK's records.

### Online Event Management

Let an Event Director set up a race or series once in Radio-Oracle and manage it
through the club's WordPress plugin. After initial setup, a typical event
should require no help from a website or store administrator. Keep today's
manual setup and read-only registration import available independently.

Complete the [independent and hosted Gray Owl tests](#gray-owl-event-director-trial-results)
and the next plugin revision's mapping improvements first. Use these phases for
event management, separate from the numbered registration import milestones.
Apply the [plain-English guidance](#plain-english-throughout-both-products)
to every preview, permission and recovery step.

- **Phase A · Event Director access and club defaults.** A webmaster sets up the
  club's templates, fees, policies, WordPress categories and time zone.
  Give a WordPress member, including a Subscriber, **Event Director**
  permission once, with optional expiration. The Event Director pairs each device
  once. Include registration access for events the Event Director creates or is assigned.
  Include personal information for new Event Directors by default.
  Respect club restrictions and existing individual choices. Keep the
  **Registration token** read-only. Check the Event Director's permission
  on every change to an event, its posts and its products. Block changes to
  unrelated items, deletion and access administration.
  Record who changed what and save linked IDs so a failed step can be
  retried without creating duplicates or overwriting someone else's edits.
- **Phase B · Draft the announcement.** Fill in a WordPress draft from the club
  template and the race or series name, date, venue, courses and registration
  deadline. Let Event Directors edit directions, instructions and other details
  and preview the post in Radio-Oracle. Show where the registration link
  will go and keep the draft private until the link works.
- **Phase C · Set up registration.** Let Event Directors adjust fees, pass discounts,
  course choices, rentals, questions and approved waiver options. Use those
  same choices to create a disabled [Ecwid product](https://docs.ecwid.com/api-reference/rest-api/products/create-product)
  and a matching plugin event with the product ID, registration window and
  field mappings. Also support linking an existing product assigned to the
  Event Director. Validate the mappings and preview the form and resulting race
  entries before opening.
  Keep the existing order reader intact. Use a separate server-side Ecwid
  app with [catalog permissions](https://docs.ecwid.com/develop-apps/app-settings)
  (`read_catalog`, `create_catalog`, `update_catalog`) and no order writes.
  Block deletion in the plugin because `update_catalog` also permits it.
  Radio-Oracle talks only to the plugin and never receives the store key.
- **Phase D · Publish and close on schedule.** On the Event Director's confirmation,
  enable registration, verify the link opens the correct product and publish
  the announcement. At the deadline, disable that product and verify that
  checkout stops, including for items already in a cart. After the event,
  hide or archive the announcement separately. Preserve orders and results.
  Use a [server schedule](https://developer.wordpress.org/plugins/cron/hooking-wp-cron-into-the-system-task-scheduler/)
  in the club's time zone so neither a running laptop nor site visits are
  required. Alert the Event Director if a step fails and offer retry, manual
  closure and reopening.
- **Phase E · Publish results.** Reuse Radio-Oracle's shared public results export
  and the IOF XML Results display where available. Preview standings, splits
  and an editable event report in the club's results section. Publish on
  confirmation and apply corrections to the same post. Exclude personal
  information, credentials and Race Files.
- **Phase F · Copy a previous event.** Offer a previous event alongside club
  defaults and an existing store item. Copy the announcement layout, fees,
  questions, rentals, mappings and results layout. Confirm new dates,
  recheck changed wording and create fresh records with new IDs. Never
  copy participants, orders, results, personal information or credentials.
- **Phase G · Club acceptance.** Rehearse the full process on private OpenARDF
  WordPress staging with the Ecwid development store and anonymized Gray
  Owl entries. Test revoked access, an interrupted publication, a deadline
  with the laptop off, corrections and rollback. Keep production untouched.
  Obtain separate approval for a supervised BOK trial. The acceptance test
  is whether a Subscriber granted Event Director access can announce an
  event, collect registrations, import competitors, run and score the races,
  publish results and close the event without administrator intervention.

### Livelox Event Export And Integration

- Add an organizer-facing Livelox export workflow so an event prepared in
  Radio-Oracle can be used for Livelox tracking and post-race route review.
  Start with event setup export; participant tracking remains in Livelox's
  existing workflows. Follow the public
  [Livelox API documentation](https://www.livelox.com/Documentation/Api) and
  [event integration workflow](https://www.livelox.com/Documentation/Api/EventIntegration).
- Use user-delegated OAuth2 Authorization Code with PKCE and the event-import
  scope. Keep access and refresh tokens in platform-appropriate secure storage,
  outside Race Files, Series archives, logs, and diagnostics. Provide clear
  sign-in, cancellation, expired-authorization, and disconnect behavior.
- Export event name, date/time interval, time zone, organizer/location details,
  categories, course assignments, and supported course/control data. Reuse
  shared models and the existing IOF XML 3.0 CourseData exporter. Preserve
  canonical control identities and make radio-orienteering mapping limitations
  visible, including unordered fox visits, beacons, spectator controls, and
  radio-specific extensions that Livelox may not interpret.
- Require a usable georeferenced map for the initial workflow. Start with a
  raster image plus world file or coordinate mapping; consider supported KMZ
  maps after representative-file validation. Review coordinate systems, map
  coverage, control alignment, and category/course connections before upload.
  Reuse Course Designer map calibration as it becomes available, while allowing
  an externally prepared map without requiring the full visual designer.
- Provide a reviewed export candidate, upload its event package and referenced
  files, display Livelox validation errors and warnings, then open Livelox for
  the organizer to complete the import into a new or existing event. Distinguish
  uploaded data from a completed import, retain non-secret event references for
  subsequent updates, and handle cancellation, partial uploads, bounded retries,
  and duplicate-prevention explicitly. Preserve Race Password protection and
  require an explicit export decision before sharing protected course data.
- Add start-list and result-list updates as a later stage after verifying the
  available API operations and reliable asynchronous completion/status feedback.
  Desktop and Android clients must not depend on receiving inbound webhooks.
  Show pending, successful, and failed updates accurately, and expose event/class
  viewer links when available.
- Keep any later GPX/TCX/FIT participant route upload separate from organizer
  export, with the participant's authorization and the route-import scope.
  Do not use user-delegated route import to bulk-upload other participants'
  tracks. Follow the public
  [route integration documentation](https://www.livelox.com/Documentation/Api/RouteIntegration).
- Share payload construction, mapping, validation, and provider interfaces
  across desktop and Android, with platform-specific authorization and file
  access. Reuse standards-based exports for other compatible applications;
  assess each provider's API separately rather than assuming universal support.
  Validate with representative maps and courses, mocked authorization/upload
  failures, and an organizer-approved end-to-end Livelox import before release.

### Race Runner GPS Track Uploads

- Add optional Race Runner upload instructions to individual finish tickets on
  desktop and Android. Let the organizer enable them per race and set the
  HTTPS upload address before going offline. Keep existing tickets and exports
  unchanged when disabled. Competitors need neither a WordPress account nor
  an email address.
- Generate one cryptographically random, private upload code per competitor
  per race, offline. Bind it to the race entry independently of the bib and
  SPORTident card. Preserve it privately across restarts, ticket reprints and
  corrected exports. Keep it with the original entry if a readout is reassigned.
  Use a fresh code for a different race, even for the same competitor.
- Print a QR link that fills in the code on the Race Runner upload page.
  Include the short web address, the same code in human-readable groups and a
  reminder to keep the ticket private. Retain the address and code on text-only
  printers. Share code generation, link construction and ticket content in
  Kotlin. Handle secure storage and printer capabilities on each platform.
- Agree with Race Runner on the code alphabet, length, normalization, hash
  algorithm and versioned XML namespace. Follow the
  [standards compatibility policy](standards-compatibility-policy.md).
  Extend the shared IOF XML 3.0 `ResultList` exporter with a Race Runner
  element under `PersonResult/Result/Extensions` for each enabled race entry.
  Include stable race and entry references and the code hash. Preserve the
  official start and finish times when available. Keep raw codes and personal
  upload links out of XML, published results, logs and diagnostics.
- After the organizer imports the results, Race Runner matches scanned and
  typed codes to the same race entry. Race Runner owns deadlines, single-use
  validation, revocation, replacements and consent to publish. A scan or
  failed upload leaves the code usable. A reprint or corrected results import
  must never reactivate a used, revoked or replaced code. Race Runner handles
  GPS submissions and processes maps entirely in the organizer's browser.
  Email attachments with the code as the subject remain a future Race Runner
  option.
- Verify both projects against the same fictional code, QR link, hash and
  result examples. Validate the XML locally against the IOF schema and check
  readers that ignore the extension. Test two entrants in one race and one
  entrant in two races. Print offline on desktop and Android Bluetooth ESC/POS
  printers, scan actual tickets and try manual entry from a text-only ticket.
  Repeat after restart, reprint, readout reassignment and corrected import.
  Confirm that each valid code opens only the intended entry.

### Live Results Providers

- Add non-ROBIS live-result providers after their network/result-service logic is
  isolated from Android WorkManager and represented through shared provider
  interfaces.

### Competition And Series

- Move desktop-only Race Series reporting and optimization helpers into shared
  code as they stabilize.
- Extend Race Series with championship overall scoring, including configurable
  point/placement rules, category scope, absent-result handling, eligibility,
  and tie-break behavior.
- Add championship exports for overall standings, per-race contributions, and
  start-slot fairness traces as derived outputs over linked Race Files plus
  lightweight series metadata.
- Add a Competition View only after the underlying series metadata,
  reconciliation, scoring, and export behavior is stable.

## Long-Term Roadmap

### Multiple Race-Day Operators

- Support coordinated registration, start, return confirmation, and download
  operators across desktop and Android while retaining useful offline operation.
  Define authoritative event ownership, operator responsibilities, and permitted
  edits before adding synchronization.
- Preserve stable competitor/control/readout identities and provenance. Detect
  conflicting assignments or edits, deduplicate repeated downloads, and review
  reconciliation after disconnected work; do not allow competing saves or
  last-write-wins behavior to silently discard accepted data.
- Provide clear connection, pending-update, and conflict status with durable
  local queues and bounded retries. Separate operator access from public result
  viewing and protect credentials and pre-event course data.
- Reuse shared services and existing transfer boundaries. Validate simultaneous
  edits, disconnect/reconnect, operator/device failure, clock differences, and
  recovery from divergent snapshots before race-day deployment. Multiple SI
  stations alone do not constitute a complete multi-operator workflow.

### Course Designer

- Add a first-class visual Course Designer for placing controls, creating
  category routes and simple graphics, editing KML-compatible appearance, and
  applying the result to a Race File or exporting only the authored overlays.
- Build the visual editor into the existing `Setup > Courses` workspace,
  retaining its controls editor, imports/exports, elevation tools, review,
  protection, and destructive actions.
- Start with offline JPG/PNG maps using world files, explicit coordinates, or
  manual calibration. Add GeoTIFF and broad CRS handling after the coordinate
  model is stable, and treat robust GeoPDF support as a later, separately
  validated milestone.
- Keep a versioned editable Radio-Oracle course-design document as the source of
  truth. KML/KMZ remains an interchange output and should omit the base map by
  default.
- Reuse existing Radio-Oracle KML/KMZ parsing, styles, exports, 2D rendering,
  import review, protected-course rules, category matching, and Course Analyzer
  behavior rather than creating a parallel course subsystem.
- Use Purple Pen as the principal course-editor UX and algorithm reference. Use
  QGIS and OpenOrienteering Mapper as geospatial workflow references and
  evaluate permissively licensed supporting components, especially GDAL, PROJ,
  PDFBox, and PDFium, without embedding GPL application code into an
  otherwise MIT-only distribution by accident.
- Follow the complete workflow, architecture, component/licensing assessment,
  staged implementation, compatibility rules, risks, and acceptance criteria in
  [`course-designer-plan.md`](course-designer-plan.md).

### Course Analyzer And Route Intelligence

- Add map-informed Course Analyzer modeling by extending the existing protected
  KML/KMZ/GPX course import, category matching, duplicate detection, elevation,
  and analysis pipeline rather than creating a separate analysis subsystem.
  Future timing should combine category factors, race-wide speed factor,
  per-leg `SS=#.##` factors, elevation, vegetation, runnability, barriers,
  water, out-of-bounds constraints, preferred corridors, and other map-derived
  impediments.
- Preserve the current category speed-factor table as a provisional input, not a
  final source of truth.
- Extract a shared course-route optimization core after the current analyzer and
  generator route choices have characterization tests. The first shared layer
  should be pure route-ordering and shortest-effective-path logic; analyzer
  report context, imported-route comparison, wait timing, and fox renumbering
  should remain layered on top.

#### Course-File Authoring And KML Boundaries

- Until the native Course Designer reaches parity, continue supporting ordinary
  KML/KMZ course construction outside Radio-Oracle. Suitable visual authoring
  tools include QGIS, OCAD, OpenOrienteering Mapper, ArcGIS Earth/Pro, Google My
  Maps, and other editors that preserve named point placemarks and named route
  `LineString` objects. QGIS is the preferred free general-purpose desktop
  option, while OCAD and OpenOrienteering Mapper are natural choices when the
  course is designed against an orienteering map.
- Keep tool limitations visible in operator guidance. ArcGIS Earth is a close
  direct KML/KMZ editor but its desktop application is Windows-only; ArcGIS Pro
  is a licensed professional GIS; Google My Maps is suitable for simple
  browser-based points and lines but is weaker for exact metadata, elevation,
  and sensitive pre-event locations; and GIS round trips through QGIS/GDAL must
  be checked for folder, style, and extension-data changes.
- Keep the Radio-Oracle `Create Course` starter KML as the recommended starting
  point for external editing. External editors must preserve recognizable
  Start, fox, spectator, beacon, and Finish names; use ordinary vector
  `LineString` geometry; and give category routes recognizable names such as
  `M21 route`. Every edited file should be test-imported before it is trusted.
- Treat KML `ExtendedData` as optional enhancement data rather than the primary
  control-matching contract. Some GIS conversions flatten folders, rewrite
  styles, or alter extension data even when point and line geometry survives.
- Document that KML attaches `description` and `ExtendedData` to a feature such
  as the enclosing `Placemark`, not to each coordinate-to-coordinate segment of
  a `LineString`. A route can therefore have one whole-route description but
  not native description text for every segment. Splitting one category route
  into separate described `LineString` placemarks is not a compatible
  Radio-Oracle workaround because those objects can be interpreted as separate
  routes.
- Continue using point/course-object descriptions for per-leg `SS=#.##`: a
  value on Start, a fox, spectator, beacon, or another recognized course object
  applies to the following leg. If arbitrary per-segment notes become a real
  requirement, define structured route metadata keyed to stable course objects
  or route-point identities and add explicit importer/model support rather than
  embedding an undocumented convention in description text.

#### Map-Knowledge Interchange And Preparation

- Use an OGC GeoPackage (`.gpkg`) as the preferred normalized vector-map
  interchange format for map-aware analysis. GeoPackage can hold multiple
  typed layers, attributes, coordinate-system metadata, and spatial indexes in
  one portable file. KML/KMZ remains appropriate for course points and routes,
  but it is not the preferred contract for a semantically classified
  vegetation/barrier dataset.
- Define a versioned Radio-Oracle map-knowledge contract with, at minimum,
  `metadata`, `symbol_rules`, `terrain_areas`, `barriers`, `corridors`, and
  `crossings` layers. Preserve source data in optional `raw_areas`, `raw_lines`,
  and `raw_points` layers so classifications can be audited and regenerated.
- Standardize attributes such as source symbol/code, normalized map class,
  speed or traversal factor, crossability, barrier penalty, confidence, notes,
  source map date, coordinate reference system, and source hash. Keep cost
  factors configurable and reviewable; do not treat a provisional vegetation
  multiplier as a universal competitor-speed truth.
- Support three practical creation paths. The OCAD path exports georeferenced
  point, line, and area objects plus symbol numbers and projection information,
  then combines and classifies them with QGIS/GDAL. The OpenOrienteering Mapper
  path opens `.ocd` or `.omap` data, manually exports a GDAL-supported vector
  format, and then normalizes it with QGIS/GDAL. The direct QGIS path draws or
  classifies the normalized layers in QGIS for small venues or maps whose source
  symbols cannot be mapped reliably.
- Treat QGIS/GDAL as the supported automation surface for inspection,
  reprojection, conversion, validation, spatial indexing, and GeoPackage
  creation. `ogr2ogr`, `ogrinfo`, and QGIS processing models are appropriate
  for repeatable developer/operator workflows, but product code and tests must
  not assume a particular local QGIS application path or installation.
- Do not design an automated conversion pipeline around the stock
  OpenOrienteering Mapper executable. Current Mapper command-line arguments
  open files in the GUI; the application does not provide a supported headless
  `--convert` or `--export` command. A future automated Mapper-based conversion
  path would require either a separately maintained GPL-compatible helper built
  from Mapper's readers/exporters or a purpose-built parser for a documented
  Mapper format such as XML-based `.xmap`.
- Make map import a reviewable operation. The preview should report source and
  target coordinate systems, map extent, overlap with the course, feature
  counts by class, invalid geometries, unknown/custom symbol codes, unclassified
  features, and barriers whose connectivity or crossing interpretation is
  uncertain. Custom OCAD/Mapper symbol sets must never be silently treated as
  standard ISOM symbols solely because their numeric codes look familiar.

#### Staged Map-Aware Analysis

- Slice 1: import and validate the versioned GeoPackage contract, preserve
  provenance, and show the classified layers and unresolved symbol mappings in
  a review surface. Keep the source map separate from the Race File when
  appropriate, but hash it and protect any derived pre-event route/control facts
  through the existing encrypted course-data path.
- Slice 2: analyze existing saved/imported route geometry without changing it.
  Report distance and proportion through each vegetation/runnability class,
  distance along preferred corridors, and intersections with water,
  out-of-bounds areas, cliffs, fences, walls, and other barriers. Barrier
  crossings should be warnings with precise map locations and source-feature
  identities.
- Slice 3: add terrain-adjusted traversal cost along an existing route. Combine
  map-class factors with the existing elevation/climb and category/race/per-leg
  speed model, and show the contribution of each assumption instead of reducing
  the result to an unexplained single number.
- Slice 4: add least-cost path calculation between course objects. Rasterize or
  tessellate the classified map at a documented resolution, represent hard
  barriers as non-traversable, give roads/trails and similar corridors suitable
  costs, preserve intentional fence gaps, and allow bridges, gates, tunnels,
  and designated crossing points to override underlying barriers. Use a
  bounded path algorithm such as A* or Dijkstra and prevent diagonal
  corner-cutting across barriers.
- Slice 5: precompute and cache directed least-cost paths between relevant
  course objects, including geometry, distance, climb, terrain cost, and
  provenance. Costs may be directional because uphill and downhill movement
  differ. Feed these pairwise paths into the existing exhaustive, Sprint-loop,
  and Foxoring heuristic route-order searches instead of rebuilding route-order
  logic inside the map subsystem.
- Slice 6: expose map-aware route geometry, alternate-route explanations,
  barrier warnings, vegetation/corridor breakdowns, confidence, and source-map
  provenance consistently in Course Analyzer UI, PDF, KML, and other analysis
  exports. Keep calculated results advisory when map coverage, classification,
  geometry, or crossing information is incomplete.
- Validate map-aware routing with small synthetic fixtures before using real
  maps: closed and open fence gaps, islands and lakes, bridges over water,
  nested vegetation polygons, overlapping corridors, one-way cliff or slope
  effects where modeled, custom/unknown symbols, CRS transformations, and
  stale-map warnings. Then compare selected real courses against expert route
  choices and field observations rather than tuning solely to match another
  application's output.

### Race Editing Model

- Add general autosave and undo on top of the existing course draft/apply,
  reviewed-import transactions, and pre-import recovery checkpoints.
- Make ordinary single-step edits autosave immediately and create a one-step
  undo checkpoint.
- Extend transaction coverage to remaining multi-step tools and bulk actions,
  including test-data insertion. Reuse the course workflow's candidate/commit
  services and add atomic autosave when a transaction is accepted; discard
  unaccepted changes on cancellation.
- Add undo that reverts an entire committed transaction, including course
  imports, calculated-route application, and fox renumbering, as one change.

### Storage

Shared SQL is not on the critical path. Keep file-backed Race File storage for
desktop while shared domain models, services, and import/export APIs stabilize.
After the desktop file workflow and shared services are stable, run a bounded
shared SQL spike with Room KMP as the baseline candidate. SQLDelight remains the
fallback/comparison option if Room KMP limitations are unacceptable.

Reasons:

- Android already has a mature Room schema, DAOs, relations, migrations, flows,
  and transactions.
- Moving persistence into shared SQL is a storage migration, not a small adapter
  change.
- Desktop Race Files remain useful for transfer, review, testing, and series
  packaging even if shared SQL is added later.

## Acceptance Criteria For Future Work

- Feature work lands behind shared tests when the behavior is platform-neutral.
- Platform-specific behavior lands behind platform smoke tests or documented
  manual hardware validation when automation is not practical.
- Android behavior does not regress when shared code grows.
- Desktop Race File compatibility is preserved across release versions.
- Release candidates pass the relevant `just` wrappers, standards inspection,
  packaging checks, and jDeploy release gates for the surfaces they affect.
