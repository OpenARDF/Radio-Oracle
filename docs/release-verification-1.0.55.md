# Radio-Oracle 1.0.55 release verification

## Release candidate

PR #42 passed all six hosted checks. The automated code review completed with no findings. The merged commit `4e795bca22c8fae7b810d31d7dd18b1e069f244b` has the same source tree as the tested head `407af4bf1cfdcd448886e2a8d395e5792a76be21`. The annotated tag `v1.0.55` points to the merged commit. [Release pull request](https://github.com/OpenARDF/Radio-Oracle/pull/42)

| Local suite | Tests | Failures or errors | Deferred to the transfer test |
| --- | ---: | ---: | ---: |
| Shared Kotlin on desktop | 779 | 0 | 0 |
| Shared Kotlin on the Android host | 779 | 0 | 0 |
| Desktop application | 1,213 | 0 | 1 |
| Android application | 356 | 0 | 1 |

The dedicated desktop–Android Room–desktop transfer passed all three steps with plain and encrypted archives. Both Eno River race copies passed course import, analysis, and PDF and KML export for all three courses. The reimport preserved all six saved station elevations, including Fox-3 at 180.179595947 m. The conflict tests cover a station whose coordinates disagree with a retained course, including rollback in Android Room.

The native macOS installation and launch, IOF schema validation, desktop navigation audit, 19 release-script tests, npm audit, and redacted secret scan passed. Android release lint found zero errors and 19 dependency or tool-version notices. Android testing used the emulator. This candidate had no physical SPORTident readout session.

The standards review outcome was **standards-pr-linked** for the optional `random_order` field. [ARDF JSON proposal #10](https://github.com/AROB-CR/radio-o-standards/pull/10)

All six hosted jobs also passed on the tagged commit. The desktop checks installed, exported from, and launched the application on x64 and ARM64. [Windows](https://github.com/OpenARDF/Radio-Oracle/actions/runs/47413841375) · [Linux](https://github.com/OpenARDF/Radio-Oracle/actions/runs/47413841215) · [Course workflows](https://github.com/OpenARDF/Radio-Oracle/actions/runs/47413841234) · [Android bundle and 16 KB emulator](https://github.com/OpenARDF/Radio-Oracle/actions/runs/47413841151)

## Public desktop distribution

GitHub published 1.0.55 as the latest release. All 14 downloaded assets matched GitHub's SHA-256 digests, including the x64 and ARM64 installers for macOS, Linux and Windows. The 118,872,100-byte GitHub package had SHA-256 `76d89db6d4266a13fae040df87ee2fc46f3af99270ffc7b7276ea23c5d9ccad1`. Its metadata identifies Java 17, jDeploy 6.1.10, the release tag and the tagged commit. The first workflow attempt could not acquire a macOS runner. The retry completed on the same tag. [GitHub release](https://github.com/OpenARDF/Radio-Oracle/releases/tag/v1.0.55) · [Installer workflow](https://github.com/OpenARDF/Radio-Oracle/actions/runs/47413930367/attempts/2)

Both live copies of the jDeploy package index matched the one attached to the tagged release and identified 1.0.55 as latest. The README's install link resolves to the [public desktop installer page](https://www.jdeploy.com/gh/OpenARDF/Radio-Oracle).

npm lists `@openardf/radio-oracle@1.0.55` as `latest`. The 118,872,053-byte tarball matched the public registry's SHA-1 and SHA-512 integrity values. Its SLSA provenance identifies the same tarball digest, the tagged commit and the repository's trusted publishing workflow. A fresh installation from npm launched the sample race on macOS with Temurin 17. [npm package](https://www.npmjs.com/package/@openardf/radio-oracle/v/1.0.55) · [Publishing workflow](https://github.com/OpenARDF/Radio-Oracle/actions/runs/47413952689) · [Sigstore entry](https://search.sigstore.dev/?logIndex=4257078670)

| npm tarball | Verified value |
| --- | --- |
| SHA-1 | `331a7e78b2269686db25b4d1f83272591879948a` |
| Integrity | `sha512-pF5KtlnzuAPAMJX0pwuRm09kX3dqKUlYB76pOUYMLoHIOqV2yXAotoF9hpOw6WDqxvVBqviUUSmIZyRy1XF/lw==` |

## Google Play internal testing

Google Play made **63 (1.0.55) available to internal testers** on December 4, 2026 at 3:01 p.m. EST. Play accepted the signed bundle for `org.openardf.radiooracle` and the English release notes. [Play Console release](https://play.google.com/console/u/1/developers/7559128284059430620/app/4974880781425514065/tracks/4701437895956528564/releases/13/details)

| Signed bundle | Verified value |
| --- | --- |
| SHA-256 | `5cce91607ba1cc2948c089ef8cecd38ccd67a214d20e6a4fe006f0405554f17e` |
| Upload certificate SHA-256 | `B1:0A:F4:2A:4A:61:64:23:84:CA:A4:8B:2E:43:9E:6D:22:16:23:11:0F:71:DB:A2:D7:89:20:22:57:DD:72:DA` |
| Minimum API / target SDK | 26 / 37 |
| ABIs | 4 |

Play reported zero newly supported or removed devices in every form factor compared with 1.0.54. Its single warning concerned missing debug symbols for the bundled third-party AndroidX DataStore native library. This limits native crash diagnostics. The static 16 KB alignment check and emulator smoke passed.

The production dashboard showed an unfinished store listing and zero closed-test opt-ins. Applying for production access requires a closed test with at least 12 testers opted in continuously for 14 days.
