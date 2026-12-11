# Radio-Oracle Android 1.0.56 release verification

Google Play made build **64 (1.0.56)** of `org.openardf.radiooracle` available to internal testers on December 4, 2026 at 5:50 p.m. EST. Play accepted the English release notes and reported zero newly supported or removed devices in every form factor. The production dashboard showed an unfinished store listing and zero closed-test opt-ins. Applying for production requires at least 12 testers opted in for 14 days. [Play Console release](https://play.google.com/console/u/1/developers/7559128284059430620/app/4974880781425514065/tracks/4701437895956528564/releases/14/details)

## Tablet verification

The Samsung SM-T220 updated its existing Play installation from 1.0.55 to 1.0.56. Android retained the original installation time and recorded Google Play as the installer. A cold launch of the updated main activity succeeded. The separate Radio-Oracle Test installation remained available.

On the same tablet, the 1.0.55b test build exercised the fixes by repeatedly entering and leaving Readouts, closing the race, and reopening Competitors in a fresh process. Competitors restored the same race. Android recorded zero crashes or hangs during that test.

## Release validation

The reviewed candidate `ae0e718562dbbfea493e7d48f1bda7ae694da3f7` and the merged commit `01586e92146dcc457d883f19f5799ad4a25d0312` have identical source trees. The annotated tag `android-v1.0.56` identifies the merged Android release. All six hosted checks passed, including the Android 16 KB emulator, course workflows, and installed-app checks for Windows and Linux on x64 and ARM64. The automated code review reported zero findings. [Release PR #44](https://github.com/OpenARDF/Radio-Oracle/pull/44)

The local Android and desktop application suites passed. The shared suite passed all 779 tests on each host. The separate archive-transfer fixture passed. Release lint reported zero errors and 19 dependency or tool-version notices.

| Signed Android App Bundle | Verified value |
| --- | --- |
| SHA-256 | `6594cede38739b5e11c43cff3a353b6a6851fc2ba3daf6855486fe3e8038f571` |
| Upload certificate SHA-256 | `B1:0A:F4:2A:4A:61:64:23:84:CA:A4:8B:2E:43:9E:6D:22:16:23:11:0F:71:DB:A2:D7:89:20:22:57:DD:72:DA` |
| Minimum API / target SDK | 26 / 37 |
| Native compatibility | All four ABIs present. Both 64-bit libraries passed 16 KB alignment checks. |

Play's one warning concerned missing native debug symbols. The bundle contains the third-party AndroidX DataStore library and the R8 mapping file. The project's existing waiver covers native symbols for this library. [Android build notes](firebase-setup.md)

## Desktop version

The Gradle and npm/jDeploy version sources advanced to 1.0.56. Both the latest public desktop GitHub release and the npm `latest` version were verified at 1.0.55 after the Android rollout. [Desktop release](https://github.com/OpenARDF/Radio-Oracle/releases/tag/v1.0.55) · [npm package](https://www.npmjs.com/package/@openardf/radio-oracle/v/1.0.55)
