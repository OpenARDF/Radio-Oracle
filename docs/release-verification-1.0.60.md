# Radio-Oracle 1.0.60 release verification

## Release and checks

[Release PR #69](https://github.com/OpenARDF/Radio-Oracle/pull/69) followed [Cloudflare PR #68](https://github.com/OpenARDF/Radio-Oracle/pull/68). The tested head `e345b0300607d02b0c6877526c6d57eae06b2778` and the merged [v1.0.60 release](https://github.com/OpenARDF/Radio-Oracle/releases/tag/v1.0.60) at `b4c63a055b79090bb994af4ce0f5777a15d4e295` share tree `a686db5c192362e8a01af8101b83f91985431893`. The release tag stays on the application commit.

All six checks passed on the candidate and the merge. Maven Central throttled some test downloads. Retries ran on unchanged commits. [Course workflow](https://github.com/OpenARDF/Radio-Oracle/actions/runs/51890883847) · [Android 16 KB emulator](https://github.com/OpenARDF/Radio-Oracle/actions/runs/51890883852) · [Linux x64 and ARM64](https://github.com/OpenARDF/Radio-Oracle/actions/runs/51890883773) · [Windows x64 and ARM64](https://github.com/OpenARDF/Radio-Oracle/actions/runs/51890883862)

Local suites passed 3,448 tests across shared desktop, shared Android, desktop and Android app targets. The two archive-dependent tests passed separately with a generated desktop archive, Android Room storage and return to desktop. Seven optional private data, lab or keyring tests were skipped. IOF validation, navigation audit, Cloudflare reference checks, jDeploy preflight and package preview passed. npm audit reported zero vulnerabilities. See the [six-format staging results](cloudflare-phase7-staging.md) for the Radio-O turns and elevation checks.

## Android

Google Play made [68 (1.0.60)](https://play.google.com/console/u/1/developers/7559128284059430620/app/4974880781425514065/tracks/4701437895956528564/releases/16/details) of `org.openardf.radiooracle` available to internal testers on December 25, 2026 at 10:40 p.m. EST. Play showed the English notes, 18,501 supported devices and no devices added or removed. Public production access remains disabled. The store listing and a closed test with at least 12 testers for 14 days are outstanding. The dashboard showed zero opted in.

The API 37 emulator exposed a stale Android parser test that rejected two visits to SI 33. The corrected test checks station codes and distinct visit positions against the existing shared rule. All 13 instrumentation tests passed. Device course storage and transfer, four IOF XML exports and the 16 KB launch test passed. The release APKs generated from the signed bundle with bundletool 1.18.3 cold-launched to the main activity on the emulator. This release used emulators for Android and skipped physical-only Android tests and desktop hardware tests requiring an operator.

| Signed bundle | Verified value |
| --- | --- |
| SHA-256 | `c2596ea9c4db6ec26ac9d3894ff3d24788115ae2167be6845a49346951f6fa3a` |
| Upload certificate SHA-256 | `B1:0A:F4:2A:4A:61:64:23:84:CA:A4:8B:2E:43:9E:6D:22:16:23:11:0F:71:DB:A2:D7:89:20:22:57:DD:72:DA` |
| Minimum API / target SDK | 26 / 37 |

The bundle includes the R8 mapping and four native ABIs. Both 64-bit libraries and bundle packaging passed 16 KB alignment checks. Play reported the known missing native debug symbols for prebuilt AndroidX DataStore. Both advertising-ID permissions were absent from the packaged manifest. Release lint found zero errors and 25 dependency or tool-version notices. [Android build notes](firebase-setup.md)

## Desktop

GitHub listed 1.0.60 as latest. All 14 downloaded assets matched the published byte counts and SHA-256 values. The 123,231,567-byte jDeploy archive had SHA-256 `b63d06b697f13179d8069f5cc0a89332302ce01df631f8e09814d2fa767b54de`. The primary and backup package indexes matched the release index. Both indexes and the [installer page](https://www.jdeploy.com/gh/OpenARDF/Radio-Oracle) identified 1.0.60 and the tagged commit. [Installer workflow](https://github.com/OpenARDF/Radio-Oracle/actions/runs/51891708380)

The [trusted publishing workflow](https://github.com/OpenARDF/Radio-Oracle/actions/runs/51892728194) passed on retry after HTTP errors during Android test setup. [npm](https://www.npmjs.com/package/@openardf/radio-oracle/v/1.0.60) listed 1.0.60 as latest. Its 123,231,504-byte archive matched the published SHA-1 and SHA-512 values. The SLSA provenance identified the tagged commit and package digest. The attestation payload hash matched [Sigstore entry 4591215090](https://search.sigstore.dev/?logIndex=4591215090).

The local macOS release image, downloaded GitHub package and fresh npm install each reported package and display version 1.0.60 on Temurin 17. The sample results CSV, final results JSON and IOF start-list XML were byte-for-byte identical across all three. The registry launch smoke passed.
