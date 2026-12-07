# Radio-Oracle Android 1.0.57 release verification

Google Play made build **65 (1.0.57)** of `org.openardf.radiooracle` available to internal testers on December 6, 2026 at 8:09 p.m. EST. The release includes English notes for the Cloudflare results fix. Play reported zero newly supported or removed devices. Its production application remains disabled pending store setup and a closed test with 12 continuously opted-in testers for 14 days. The dashboard showed zero opted-in testers. [Play Console release](https://play.google.com/console/u/1/developers/7559128284059430620/app/4974880781425514065/tracks/4701437895956528564/releases/15/details)

## Publishing and device verification

The corrected Android synchronizer retrieved all 147 public files in the five-entry results site, including the Eno race, from the live Cloudflare Pages deployment. Their paths, sizes, and SHA-256 hashes matched the Mac's archive. The regression tests cover genuine missing files, homepage responses to missing files, linked course diagrams, split downloads, and required series data. [Publishing fix](https://github.com/OpenARDF/Radio-Oracle/pull/46)

The Samsung SM-T220 updated its existing Google Play installation from 1.0.56 (64) to 1.0.57 (65). Android retained the original installation time and identified Google Play as the installer. The updated main activity cold-launched successfully in 1.1 seconds.

## Release validation

The reviewed candidate `f21ffc20f42ca5d730af0b7ebd48ea75d5457597` and the merged release commit `b3c5e3e18bb6b58f8cbcd1d2ae0ffdf25002c035` have identical source trees. The annotated tag `android-v1.0.57` identifies the release. All six hosted checks passed, including the Android 16 KB emulator and the Windows and Linux installed-app checks on x64 and ARM64. The automated code review reported zero findings. [Release PR](https://github.com/OpenARDF/Radio-Oracle/pull/47)

The Android, shared, desktop, and archive-transfer suites passed. Release lint reported zero errors and 19 dependency or tool-version notices. The signed bundle includes its R8 mapping file and all four native ABIs. Both 64-bit libraries passed 16 KB alignment checks. Play reported its existing warning about debug symbols for the prebuilt AndroidX DataStore library. [Android build notes](firebase-setup.md)

| Signed bundle | Verified value |
| --- | --- |
| SHA-256 | `776c79fa661b68d2d31464e8c741d905e0593dad2fcf55cf616e3170bab419e3` |
| Upload certificate SHA-256 | `B1:0A:F4:2A:4A:61:64:23:84:CA:A4:8B:2E:43:9E:6D:22:16:23:11:0F:71:DB:A2:D7:89:20:22:57:DD:72:DA` |
| Minimum API / target SDK | 26 / 37 |

The desktop version in source is 1.0.57. The latest distributed desktop version on GitHub and npm is 1.0.55. [Desktop installers](https://github.com/OpenARDF/Radio-Oracle/releases/tag/v1.0.55) · [npm package](https://www.npmjs.com/package/@openardf/radio-oracle/v/1.0.55)
