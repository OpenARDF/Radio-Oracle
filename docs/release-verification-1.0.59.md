# Radio-Oracle 1.0.59 desktop release verification

## Release candidate

[PR #55](https://github.com/OpenARDF/Radio-Oracle/pull/55) fixed replacement of a pending Livelox upload. The tested head, `b564e6ddf180037f8c1ed589b96c495f828724c5`, has the same source tree as the merged commit `0184f9fb570a2d75d48d39f2e6691ffa4dd1cea1`. The `v1.0.59` tag points to the merged commit. The earlier 1.0.58 publication jobs were cancelled.

The regression test reproduced the stale handoff. It now checks two uploads in one dialog, the second map and course payloads, and status checks after the reviewed inputs or server upload change. The live synthetic trial changed both the map and class and saved only the replacement course, Start → 32 → 31 → Finish. Livelox showed the event was unlisted and confirmed its separately configured publication time.

Local shared, Android host, Android app, and desktop suites passed 3,209 tests with six fixture-dependent skips. Android debug assembly, the macOS app image, the six-runtime jDeploy bundle, release preflight, and npm package preview passed. npm audit found zero vulnerabilities.

All six hosted checks passed on the candidate and the tagged source. [Windows x64 and ARM64](https://github.com/OpenARDF/Radio-Oracle/actions/runs/50413006438) · [Linux x64 and ARM64](https://github.com/OpenARDF/Radio-Oracle/actions/runs/50413006453) · [Course workflows](https://github.com/OpenARDF/Radio-Oracle/actions/runs/50413006423) · [Android native compatibility](https://github.com/OpenARDF/Radio-Oracle/actions/runs/50413006525)

## Public desktop distribution

GitHub lists 1.0.59 as its latest release. All 14 downloaded assets matched GitHub's sizes and SHA-256 digests. The installers cover macOS, Windows, and Linux on x64 and ARM64. The 119,188,732-byte GitHub jDeploy archive has SHA-256 `d06e295cbc2e41aff013ac7c34125ff2465ec79ccb4aec1ee4ecb412c522af39`. Both public jDeploy package indexes match the released index and point to 1.0.59 and the tagged commit. [GitHub release](https://github.com/OpenARDF/Radio-Oracle/releases/tag/v1.0.59) · [Installer workflow](https://github.com/OpenARDF/Radio-Oracle/actions/runs/50420746864) · [Desktop installer page](https://www.jdeploy.com/gh/OpenARDF/Radio-Oracle)

npm lists `@openardf/radio-oracle@1.0.59` as `latest`. The 119,188,780-byte tarball matched the public registry's SHA-1 and SHA-512 integrity values. Its public SLSA provenance identifies the same package digest and the tagged commit. The attestation payload hash matches the public Rekor entry. [npm package](https://www.npmjs.com/package/@openardf/radio-oracle/v/1.0.59) · [Publishing workflow](https://github.com/OpenARDF/Radio-Oracle/actions/runs/50420775340) · [Sigstore entry](https://search.sigstore.dev/?logIndex=4475932900)

A fresh macOS npm installation reported package and display version 1.0.59 and exported sample results CSV, results JSON, and IOF start-list XML with Temurin 17. The separate npm GUI smoke exited before the startup log showed a window in the command runner. Hosted Windows and Linux installer launches passed. This was a desktop publication.
