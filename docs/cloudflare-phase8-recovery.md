# Cloudflare results privacy and recovery

## Recover a publication

1. Stop other publishers. Record the project, branch, visitor URL,
   previous deployment ID and any newly accepted deployment ID. Never
   copy tokens, account settings, transfer codes or private records into
   a support report.
2. Check the active deployment in Pages. If an upload stopped before
   submission and the previous deployment is still active, verify its
   files and retry from that deployment. If the connection dropped during
   submission, check whether Pages accepted it before taking another action.
3. If Pages accepted the deployment, allow propagation time. Compare fresh
   downloads from the selected branch with the intended files, including
   binaries and unlinked downloads. Check an ordinary visitor request too.
   An unchanged local mirror tells you nothing about which site is live.
4. For a bad production-branch deployment, confirm the intended previous
   version is safe and that nobody else has published since the incident.
   Use [Pages rollback](https://developers.cloudflare.com/pages/configuration/rollbacks/)
   to restore a known-good successful production deployment. For a preview
   branch, republish a verified copy to that preview branch. Never restore
   a version known to contain private data.
5. Confirm the selected deployment and compare every public path and file
   digest again. Check standings, split downloads and old course links.
   Resume publishing from the restored site only after verification.

For a repeatable comparison, create an inventory from a trusted site
directory before the change. Keep it outside that directory. After
recovery, verify the visitor URL against that same inventory. For example,
with a local copy of the staging baseline, run the first command before
the exercise and the second after restoration.

```sh
just course-publication-manifest ./staging-baseline ./prior-inventory.json
just course-publication-verify https://openardf-results-staging.pages.dev ./prior-inventory.json
```

This checks expected files. Separately test the old URLs of any artifacts
that should have disappeared. A new inventory made from suspect downloads
cannot establish whether recovery succeeded.

### What the apps check

Desktop and Android use the same candidate inventory and privacy checks.
The publisher checks for the configured account ID, token and settings
transfer prefix in paths, uploaded bytes and Pages configuration files.
It also checks known legacy results layouts, including organizer columns,
personal XML fields and registrations without results in JSON. This is
specific to Radio-Oracle exports. Review free text, images and files from
other generators separately.

The previous deployment's file list includes files with no visible link.
An unavailable or invalid inventory stops publication. After submission,
the publisher checks current files against their expected SHA-256 digests
and probes removed paths on the visitor host without API credentials.
Only HTTP 404, HTTP 410 or an exact copy of the new root page counts as
absent. Pages can serve that page for missing paths. A network error,
unexpected response or old content fails verification after retries.
The apps never roll back a site automatically.

## Staging rehearsal

On December 26, 2026, the macOS and Android 1.0.60a test builds
used synthetic data on the separate staging project. The emulator rendered
the results-only event. A desktop test driver used the shared publisher
and the desktop HTTP transport for the staging requests. The retained
[six-format series](https://openardf-results-staging.pages.dev/2026-07-27-six-event-formats-series/)
remained byte-identical across both replacements. It covers orienteering
Classic, Sprint and Score-O plus Radio-O Classic, Foxoring and Sprint.

| Step | Files verified | Observed outcome |
| --- | ---: | --- |
| Interrupt asset upload | 134 | The injected disconnect occurred before submission. The active deployment and local mirror stayed unchanged. |
| [Remove Radio-O Classic from the mixed event](https://a58575e6.openardf-results-staging.pages.dev/2026-07-27-mixed-courses/) | 131 | Its SVG, PNG and runner route disappeared. The foot course retained its elevation profile. |
| [Publish results only](https://7989defe.openardf-results-staging.pages.dev/2026-07-27-mixed-courses/) | 127 | All seven original graphics URLs stopped serving the old graphics, including the remaining profile. |
| [Restore the mixed event](https://openardf-results-staging.pages.dev/2026-07-27-mixed-courses/) | 134 | Manual rollback restored the original staging deployment. Every fresh download matched the original inventory. |

For the results-only publication, the test transport supplied the previous
catalog to the verifier twice after Cloudflare accepted the new deployment.
The publisher reported the mismatch, submitted once and left the previous
mirror intact. Independent downloads confirmed that the new site was
actually live before the manual rollback. The stable staging site now
shows both categories again. Physical Android testing remains in Phase 9.

The 1.0.60b follow-up passed 15 instrumentation checks on an Android
API 37 emulator with 16 KB pages. Two temporary rehearsal tests covered
replacement and discarded staging, plus refusal of retained identifiers,
credentials and stale removed URLs. The packaged desktop reader also
retained the repaired archive and all three staging states byte for byte.
The repository verification command independently matched 134 of 134
restored staging files and 147 of 147 repaired live files.

The headless emulator logged a graphics buffer error on launches that
stopped at the Android notification prompt. With notifications kept denied
on a fresh, disposable emulator, the main activity resumed, all 15 checks
passed and the crash log was empty. No physical device was used.

## Archive review

The review covered 51 existing results deployments and eight existing
staging deployments. It checked 1,160 distinct objects against Pages
content hashes, including unlinked files. Checks included the synthetic
private values, configured credentials, structured fields and extracted
PDF text. The configured API token was absent from the inspected content.
One historical encrypted map archive could be checked only as published
bytes. Its contents remain unverified.

The site owner authorized a private repair followed by replacement of the
[current archive](https://openardf-results.pages.dev/) if results and
links were preserved. Nine races contained personal SI numbers. Four also
contained birth years and competitor IDs. The repair removed private
fields, excluded 13 registrations without results and anonymized a card
number used as a practice name. It preserved all 147 standings, 147 paths,
84 HTML link references and 980 CSV split rows. All nine IOF documents
passed schema checks. All 68 PDF pages were rendered and compared. Fresh
and ordinary requests matched the verified private copy for every path.

## Historical deployment removal

After the live repair, a fresh download confirmed sensitive results at
each of 44 older deployments. Six also included the account ID. On
December 26, 2026, the site owner authorized deletion of those 44 deployments.
Each ID, project, branch and file inventory matched the private review
list before removal. Cloudflare confirmed all 44 deletions. Each deleted
record then returned HTTP 404. All eight other deployments remained listed.

The retired hosts had 3,683 file paths. Including directory URLs and
extensionless HTML links brought the total to 4,231 distinct URLs. Every
URL returned HTTP 404 twice, once with an ordinary GET and once with a
cache-bypassing GET. These 8,462 unauthenticated checks covered the
homepages, direct downloads and unlinked files.

The same sanitized deployment remained active. The repository verifier
matched all 147 public files before and after removal. Independent SHA-256
checks also matched every file on both the visitor host and the active
deployment host. This closes the Phase 8 historical privacy check for the
hosted archive. Deletion cannot recall copies that visitors already saved.
Use the sanitized deployment as the recovery baseline.
