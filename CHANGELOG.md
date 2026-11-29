## [1.1.4](https://github.com/teameffort-a11y/morphe-patches/compare/v1.1.3...v1.1.4) (2026-11-29)


### Bug Fixes

* Debug APK workflow, keep the original package name ([fab4f5c](https://github.com/teameffort-a11y/morphe-patches/commit/fab4f5c9ef029ee110b28501a98fe7fff3da7143))

## [1.1.3](https://github.com/teameffort-a11y/morphe-patches/compare/v1.1.2...v1.1.3) (2026-11-29)


### Bug Fixes

* renamed browser (app.vela.browser) stuck on the splash screen ([7999ab6](https://github.com/teameffort-a11y/morphe-patches/commit/7999ab6fae566cf0cfc62a5fce3877d55cdc3576))

## [1.1.2](https://github.com/teameffort-a11y/morphe-patches/compare/v1.1.1...v1.1.2) (2026-11-29)


### Bug Fixes

* crash report in Download/, control APK to isolate startup crashes ([c3c94a5](https://github.com/teameffort-a11y/morphe-patches/commit/c3c94a566fae4cd101116fa101856b3c8c205cb9))

## [1.1.1](https://github.com/teameffort-a11y/morphe-patches/compare/v1.1.0...v1.1.1) (2026-11-29)


### Bug Fixes

* browser stuck on the splash screen — crash record, safe mode, safer VPN button ([580151e](https://github.com/teameffort-a11y/morphe-patches/commit/580151efbe61d2fb80211c5ce605f50b22541d78))

# [1.1.0](https://github.com/teameffort-a11y/morphe-patches/compare/v1.0.0...v1.1.0) (2026-11-29)


### Features

* in-browser VPN button, own package name (app.vela.browser) ([d2b5ea5](https://github.com/teameffort-a11y/morphe-patches/commit/d2b5ea5cf23f272ca3c7ba56999317e60904a183))

# 1.0.0 (2026-11-29)


### Bug Fixes

* correct Copilot fingerprint, telemetry guard, and package rename ([b54f01d](https://github.com/teameffort-a11y/morphe-patches/commit/b54f01d538cbfc71b5100f1020790062f0755f2c))
* **notifications:** invoke callback in requestDeviceToken to prevent LifetimeAssert crash on Canary ([5776a26](https://github.com/teameffort-a11y/morphe-patches/commit/5776a269accf13b0a98e5681d580960f517109f3))
* preserve Edge account state helpers in Copilot patch ([7a61342](https://github.com/teameffort-a11y/morphe-patches/commit/7a61342e29a7323412caf1d4f4cbe7b0b943b314))
* remove 'v' prefix from version in patches-list.json ([4a6e42c](https://github.com/teameffort-a11y/morphe-patches/commit/4a6e42c5cf5cda86a8cac64758314d4e4db2203f))
* remove Zulu 'Z' suffix from created_at in patches-bundle.json ([3d17500](https://github.com/teameffort-a11y/morphe-patches/commit/3d17500533f7ce12e44fa164db7a6a4d8a9f85fe))
* repair dependabot target, guard bodyless log methods, drop dead code ([806dc48](https://github.com/teameffort-a11y/morphe-patches/commit/806dc489faf3f1f87c1d26abd3b47b451086c863))
* resolve readme table formatting and clean up memory file structure ([afe685d](https://github.com/teameffort-a11y/morphe-patches/commit/afe685d087f8d86a3058034320897427b4042b5b))
* restrict patches compatibility to Microsoft Edge and bump to v1.30.1 ([7bcf158](https://github.com/teameffort-a11y/morphe-patches/commit/7bcf1586317b639931a07fcd26a42f31c4042ad1))


### Features

* add Change package name patch with configurable target package ([108b812](https://github.com/teameffort-a11y/morphe-patches/commit/108b812d1e42f0956660fe6edb5e3c5cb25895cf))
* add Edge Canary support, upgrade Edge to v152.0.4191.65 and Canary to v155.0.4269.0 ([1287b13](https://github.com/teameffort-a11y/morphe-patches/commit/1287b13287811dfb1c06ac6745f07374cc5059ae))
* add version synchronization script and update project metadata and documentation ([d848bc8](https://github.com/teameffort-a11y/morphe-patches/commit/d848bc81b679b7fbd409dde6db4d1d6405d48d28))
* In-browser VPN patch (usque WARP over HTTP/2, WARP → WireGuard → WARP chain) ([df33ef6](https://github.com/teameffort-a11y/morphe-patches/commit/df33ef600d1f28724c7b3921b043573a23e27b36))
* remove dev branch and pre-release config ([76358f6](https://github.com/teameffort-a11y/morphe-patches/commit/76358f6f2f42898a6caf0dd936c8d6a099ef385d))
* upgrade Edge base APK to v149.0.4022.53 and refactor telemetry patch ([f0ccbe9](https://github.com/teameffort-a11y/morphe-patches/commit/f0ccbe94d12742f606f4b871d33665e70151b87c))
* upgrade Edge base APK to v150.0.4078.81 ([3ffa09f](https://github.com/teameffort-a11y/morphe-patches/commit/3ffa09f44301d84cc83a7c817dc34856880712b2))
* upgrade Edge base to v151.0.4129.70, harden telemetry, add news notification patch ([38d36ff](https://github.com/teameffort-a11y/morphe-patches/commit/38d36ff81a57ad2590e3023baec1cac2d3b8788e))
* upgrade to Morphe 2.x toolchain and support Edge 157 / Canary 159 ([2478c9c](https://github.com/teameffort-a11y/morphe-patches/commit/2478c9c41a9dc84f3544934213e03eb818681e7b))


### Reverts

* downgrade conventional-changelog-conventionalcommits to 9.3.1 ([3160211](https://github.com/teameffort-a11y/morphe-patches/commit/31602115fb6169d5e71d7095c65b8bb73af5b9f0))

## [1.37.2](https://github.com/quantavil/edge-morphe-patches/compare/v1.37.1...v1.37.2) (2026-11-14)


### Bug Fixes

* preserve Edge account state helpers in Copilot patch ([7a61342](https://github.com/quantavil/edge-morphe-patches/commit/7a61342e29a7323412caf1d4f4cbe7b0b943b314))

## [1.37.1](https://github.com/quantavil/edge-morphe-patches/compare/v1.37.0...v1.37.1) (2026-11-14)


### Bug Fixes

* correct Copilot fingerprint, telemetry guard, and package rename ([b54f01d](https://github.com/quantavil/edge-morphe-patches/commit/b54f01d538cbfc71b5100f1020790062f0755f2c))

# [1.37.0](https://github.com/quantavil/edge-morphe-patches/compare/v1.36.1...v1.37.0) (2026-11-14)


### Features

* upgrade to Morphe 2.x toolchain and support Edge 157 / Canary 159 ([2478c9c](https://github.com/quantavil/edge-morphe-patches/commit/2478c9c41a9dc84f3544934213e03eb818681e7b))

## [1.36.1](https://github.com/quantavil/edge-morphe-patches/compare/v1.36.0...v1.36.1) (2026-09-14)


### Bug Fixes

* **notifications:** invoke callback in requestDeviceToken to prevent LifetimeAssert crash on Canary ([5776a26](https://github.com/quantavil/edge-morphe-patches/commit/5776a269accf13b0a98e5681d580960f517109f3))

# [1.36.0](https://github.com/quantavil/edge-morphe-patches/compare/v1.35.0...v1.36.0) (2026-09-14)


### Features

* add Edge Canary support, upgrade Edge to v152.0.4191.65 and Canary to v155.0.4269.0 ([1287b13](https://github.com/quantavil/edge-morphe-patches/commit/1287b13287811dfb1c06ac6745f07374cc5059ae))

# [1.35.0](https://github.com/quantavil/edge-morphe-patches/compare/v1.34.0...v1.35.0) (2026-08-19)


### Features

* add Change package name patch with configurable target package ([108b812](https://github.com/quantavil/edge-morphe-patches/commit/108b812d1e42f0956660fe6edb5e3c5cb25895cf))

# [1.34.0](https://github.com/quantavil/edge-morphe-patches/compare/v1.33.0...v1.34.0) (2026-08-19)


### Features

* upgrade Edge base to v151.0.4129.70, harden telemetry, add news notification patch ([38d36ff](https://github.com/quantavil/edge-morphe-patches/commit/38d36ff81a57ad2590e3023baec1cac2d3b8788e))


### Reverts

* downgrade conventional-changelog-conventionalcommits to 9.3.1 ([3160211](https://github.com/quantavil/edge-morphe-patches/commit/31602115fb6169d5e71d7095c65b8bb73af5b9f0))

# [1.33.0](https://github.com/quantavil/edge-morphe-patches/compare/v1.32.0...v1.33.0) (2026-07-19)


### Bug Fixes

* repair dependabot target, guard bodyless log methods, drop dead code ([806dc48](https://github.com/quantavil/edge-morphe-patches/commit/806dc489faf3f1f87c1d26abd3b47b451086c863))


### Features

* upgrade Edge base APK to v150.0.4078.81 ([3ffa09f](https://github.com/quantavil/edge-morphe-patches/commit/3ffa09f44301d84cc83a7c817dc34856880712b2))

# [1.32.0](https://github.com/quantavil/edge-morphe-patches/compare/v1.31.0...v1.32.0) (2026-06-11)


### Features

* remove dev branch and pre-release config ([76358f6](https://github.com/quantavil/edge-morphe-patches/commit/76358f6f2f42898a6caf0dd936c8d6a099ef385d))
* upgrade Edge base APK to v149.0.4022.53 and refactor telemetry patch ([f0ccbe9](https://github.com/quantavil/edge-morphe-patches/commit/f0ccbe94d12742f606f4b871d33665e70151b87c))

# [1.31.0](https://github.com/quantavil/edge-morphe-patches/compare/v1.30.1...v1.31.0) (2026-06-06)


### Bug Fixes

* remove 'v' prefix from version in patches-list.json ([4a6e42c](https://github.com/quantavil/edge-morphe-patches/commit/4a6e42c5cf5cda86a8cac64758314d4e4db2203f))
* remove Zulu 'Z' suffix from created_at in patches-bundle.json ([3d17500](https://github.com/quantavil/edge-morphe-patches/commit/3d17500533f7ce12e44fa164db7a6a4d8a9f85fe))
* resolve readme table formatting and clean up memory file structure ([afe685d](https://github.com/quantavil/edge-morphe-patches/commit/afe685d087f8d86a3058034320897427b4042b5b))


### Features

* add version synchronization script and update project metadata and documentation ([d848bc8](https://github.com/quantavil/edge-morphe-patches/commit/d848bc81b679b7fbd409dde6db4d1d6405d48d28))
