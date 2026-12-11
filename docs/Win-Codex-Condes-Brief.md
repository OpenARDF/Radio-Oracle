# Condes to Livelox comparison for Win Codex

Read the [Radio-Oracle Livelox plan](Radio-Oracle-Livelox-Plan.md), especially the course interpretation experiment and the limits on updating an event. Use the existing `codex/livelox-plan` branch in `OpenARDF/Radio-Oracle` for this documentation review.

Please investigate how the installed Windows version of Condes exports to Livelox. We are planning Radio-Oracle support. The goal is to identify what a race organizer can accomplish and exactly what survives in Livelox.

## Boundaries

Start with the offline steps. Work on a disposable project using invented data and a map cleared for testing. Leave real events, accounts, application settings and Radio-Oracle source untouched. Do not install or update software, sign in, authorize access, upload, publish or modify any remote event without Charles’s specific approval. Do not collect tokens, private URLs, browser traffic or credentials. If a step is blocked, record where and continue with independent checks.

## Specific comparison for Condes 11

A separate Condes 11.0.1 IOF export from a local Score-O event marked even start and finish as random order and included per-control scores. Please use an invented example to check whether your installed version does the same, then distinguish the native upload wizard from the manual file export. Report your exact build. If it differs, do not change versions.

## Offline walkthrough

1. Record the Condes version, Windows version and map type. Compare the installed screens with [Condes help](https://www.condes.net/onlinehelp/HIDD_EXPORT_LIVELOX_1.html). Note whether the dialog can open without a usable georeference.
2. Prepare an ordinary course with two classes sharing it, a second course left unchecked, a repeated visit to one control and an obvious asymmetric bend or ring cut. If supported, add an any-order score course. Include a moved label and a forbidden area if convenient.
3. Open **Export → Upload maps and courses to Livelox**. Capture each screen up to authorization. Record defaults, selection by course versus class, map selection, resolution, name and dates, time zone, publication options, validation, cancellation, and any options for linking or updating. Mark anything hidden behind sign-in as unobserved.
4. In a separate local file export, inspect IOF XML 3.0 and KMZ if available. Record class assignments, repeated visits, score or random-order flags, start and finish, map overlay, SVG and control codes. Report whether the unchecked course’s unique station appears. A locally exported file is evidence about that export only. Do not infer the direct upload’s wire format from it.
5. If feasible, repeat with a missing world file or unknown coordinate system on a disposable copy. Record the exact error, when it occurs and how the organizer can recover.

## Optional test only after separate approval

Use only a designated disposable Livelox test event with an agreed visibility window. Stop if a safe test cannot be assured.

1. Observe when the browser opens and what decisions the desktop application makes versus the website. Compare the selected classes, map scale, control positions, cuts, bends, labels and omitted course in the Livelox preview.
2. Check whether score controls become a fixed route, whether Rogaining must be selected manually, and whether two classes can have different eligible controls. Record any manual repairs, validation warnings and what remains unsupported.
3. Save and reopen the local project. Move a control, rename one course, and use the update option for that same disposable event only if approved. Record replacement versus duplication, what is retained, what happens to a removed course, and whether a new event can still be selected. Check what Cancel does before the final website step. Do not delete or publish anything.
4. If available, inspect the options for a second map and the relay-variation filter without uploading extra data.

## Report the findings to Mac Codex

Provide a short table with the action, expected behavior, observed behavior, manual steps, and screenshot or evidence. Keep the report self-contained. Describe the evidence in text, using short, sanitized examples from synthetic data. Keep screenshots and exports local unless Charles approves sharing them. Label each observation as tested locally, verified on Livelox, documented only, or unknown.

The three most useful answers are how updates work after reopening, how any-order courses and class subsets behave, and which map graphics survive. Please separate those answers from routine wizard details.

### Return procedure

1. Fetch `origin` and verify that `origin/codex/livelox-plan` contains both planning documents. Use a clean checkout of that topic branch or a separate worktree if another task is in progress. Fast-forward only. Preserve other work.
2. Write **`docs/Win-Codex-Condes-Findings.md`** on that same branch. Include the date, tested versions, starting commit, comparison table, unresolved questions, and recommended changes to the plan. If only offline checks were possible, return those findings now and list the untested steps. Leave the two planning documents and application code unchanged.
3. Add a short entry addressed to **Mac Codex** in [CODEX_MAILBOX.md](../CODEX_MAILBOX.md) with the branch, report path, key findings and outstanding decisions. Preserve unrelated messages. Exclude credentials, private links, real participant information and unpublished maps.
4. Stage only the report and mailbox entry. Check the staged diff and run `git diff --cached --check`. Commit and push to `origin/codex/livelox-plan` when Charles authorizes the return push. Never force-push, merge, or push to `Development1` or `main`.
5. Verify that GitHub shows the report at the pushed commit. Give Charles the branch, full commit SHA, a permanent GitHub link to the report, and a one-sentence summary to relay to Mac Codex. If the branch is unavailable or the push is blocked, return the report text and the reason to Charles instead. Do not leave the only copy in a Windows checkout.

Mac Codex can then read the report at the supplied commit, compare the findings against the proposed release criteria, and update the plan after review.
