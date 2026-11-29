<div align="center">
  <img src="logo.svg" width="128" height="128" alt="Vela Patches logo" />
  <h1>Vela Patches</h1>
  <p>Morphe-compatible patch set for the <code>com.microsoft.emmx</code> Chromium browser (stable and Canary) on Android, with an in-browser VPN. Not affiliated with or endorsed by Microsoft.</p>

  <p>
    <a href="https://github.com/teameffort-a11y/morphe-patches/releases"><img src="https://img.shields.io/github/v/release/teameffort-a11y/morphe-patches?style=for-the-badge" alt="GitHub Release" /></a>
    <a href="LICENSE"><img src="https://img.shields.io/github/license/teameffort-a11y/morphe-patches?style=for-the-badge" alt="License" /></a>
    <a href="documentation/README.md"><img src="https://img.shields.io/badge/Documentation-local-blue?style=for-the-badge" alt="Developer Docs" /></a>
  </p>
</div>

> [!TIP]
> **Downloads**: Download pre-compiled `.mpp` patch bundles or pre-patched, signed APKs directly from [GitHub Releases](https://github.com/teameffort-a11y/morphe-patches/releases):
> * `vela-browser-<version>-arm64.apk` — Patched Microsoft Edge (Stable)
> * `vela-browser-canary-<version>-arm64.apk` — Patched Microsoft Edge Canary

---

## 🩹 Patches<!-- PATCHES_START -->
> **[v1.1.2](https://github.com/teameffort-a11y/morphe-patches/releases/tag/v1.1.2)**&nbsp;&nbsp;•&nbsp;&nbsp;`main`&nbsp;&nbsp;•&nbsp;&nbsp;10 patches total
<details open>
<summary>📦 Microsoft Edge&nbsp;&nbsp;•&nbsp;&nbsp;5 patches</summary>
<br>

**🎯 Supported versions:**

| 157.0.4341.53 |
| :---: |

| 💊&nbsp;Patch | 📜&nbsp;Description |
|----------|----------------|
| [Copilot feature toggle](#copilot-feature-toggle) | Disables all Copilot and Bing Chat feature flags by forcing boolean feature evaluation methods to return false. |
| [Disable news notifications](#disable-news-notifications) | Disables Bing news and weather push notifications by short-circuiting device push token registration and notification dispatch services. |
| [Telemetry elimination](#telemetry-elimination) | Eliminates Microsoft Edge telemetry and tracking by redirecting data collection endpoints (OneCollector, AppCenter, Adjust) to localhost and short-circuiting OneDS and Adjust tracking methods. |
| [Change package name](#change-package-name) *(optional)* | Changes the application package name in AndroidManifest.xml (e.g. for media display whitelist compatibility or cloning). |
| [Disable Play Store updates](#disable-play-store-updates) *(optional)* | Disables Play Store updates by setting the version code to the maximum allowed. This patch does not work if the app is installed by mounting and may cause unexpected issues with some apps. |

</details>

<details open>
<summary>📦 Microsoft Edge Canary&nbsp;&nbsp;•&nbsp;&nbsp;5 patches</summary>
<br>

**🎯 Supported versions:**

| 159.0.4399.0 |
| :---: |

| 💊&nbsp;Patch | 📜&nbsp;Description |
|----------|----------------|
| [Copilot feature toggle](#copilot-feature-toggle) | Disables all Copilot and Bing Chat feature flags by forcing boolean feature evaluation methods to return false. |
| [Disable news notifications](#disable-news-notifications) | Disables Bing news and weather push notifications by short-circuiting device push token registration and notification dispatch services. |
| [Telemetry elimination](#telemetry-elimination) | Eliminates Microsoft Edge telemetry and tracking by redirecting data collection endpoints (OneCollector, AppCenter, Adjust) to localhost and short-circuiting OneDS and Adjust tracking methods. |
| [Change package name](#change-package-name) *(optional)* | Changes the application package name in AndroidManifest.xml (e.g. for media display whitelist compatibility or cloning). |
| [Disable Play Store updates](#disable-play-store-updates) *(optional)* | Disables Play Store updates by setting the version code to the maximum allowed. This patch does not work if the app is installed by mounting and may cause unexpected issues with some apps. |

</details>

<!-- PATCHES_END -->

## 🛡️ In-browser VPN

An Opera-style VPN for the browser only: its traffic goes through a private SOCKS5 port on
`127.0.0.1` served by a bundled [usque](https://github.com/Diniboy1123/usque) build
(MASQUE). No system VPN slot is used, so another VPN app can run alongside it.

- **WARP** (one hop): register a Cloudflare WARP identity in the app; HTTP/2 over TCP 443 by
  default (QUIC selectable), MTU 1280, fixed 1350-byte QUIC packets, keepalive/reconnect and
  DoH + DNSSEC defaults from rethink-app-masque.
- **Chain**: WARP → your WireGuard server (paste `wg0.conf`) → a second WARP identity as exit,
  all nested in one `usque chain` process; wg0's MTU is fitted inside WARP1 automatically.
- **Fail-closed**: one fixed proxy, no direct fallback; local DNS, QUIC and non-proxied WebRTC
  UDP are off; Edge's own background requests use the same proxy (each toggleable).
- **Keys** sealed with Android Keystore (AES-GCM) and passed to usque through stdin only.

- **In the browser**: a floating **VPN** button on the edge of the browser window — green when
  connected, amber while connecting, grey when off. Tap it for on/off, status, a connection test,
  restart and settings; drag it anywhere. It hides during fullscreen video and can be turned off.

Open the full settings from the button, the **Browser VPN** launcher icon or a long-press on the
app icon. Turn it on (it registers WARP for you), then tap **Restart the browser now**.

### 🩺 If the browser does not start

Any crash is saved to **Download/vela-browser-crash-….txt** (open it in your Files app, even if the
browser never starts) and shown in **Browser VPN** (launcher icon) → Diagnostics → **Copy last
crash**. Each release also has a `-control-debug.apk`: the same base without the VPN and package-name
patches, signed with the same key. If the control also fails on a phone, the base build is the
problem; if it works, install the `-edge-package` build over it to test the VPN patch alone. After 2 starts in a row that crash early, the next start runs in **safe mode** (VPN
routing and the in-browser button off for that start), so a crash loop clears itself.

### 📦 Own package name

**Change package name** (on by default) installs the patched browser as `app.vela.browser`
(Canary: `app.vela.browser.canary`), next to the original app. Permissions, provider authorities,
process names and Intune's GPU-process pattern follow the new name; component names stay as they
are. Microsoft account sign-in and sync do not work under another package. "Test connection" shows the exit IP
and Cloudflare colo. arm64 devices only.

How it hooks in: `org.chromium.base.CommandLine.init` gets `--proxy-server=socks5://127.0.0.1:<port>`
(plus the leak guards) before Chromium's native library loads; `ProxyChangeListener.getProperty`
reports the same proxy; `libusque.so` ships in `lib/arm64-v8a` (SHA-256 pinned) and runs as a
child process of the browser with a watchdog.

### CI: building and deploying the patched APK

- **Build patched APK** (`build-patched-apk.yml`) runs after every release, or by hand, and attaches
  two debug APKs (+ `.sha256`, build provenance) to the release on the Releases page:
  `vela-browser-<version>-arm64-debug.apk` (own package `app.vela.browser`, installs next to the
  original) and `vela-browser-<version>-arm64-edge-package-debug.apk` (original package, replaces it). Base: a URL you give it, or a `base-apk` release (`browser_base.apk`/`.apkm`/`.xapk`)
  for a full build of the current version; with nothing uploaded it starts from upstream's published
  Edge 151 build (SHA-256 pinned) and adds the VPN and package-name patches on top. Signed with a
  stable debug key kept in the Actions cache (or your `RELEASE_*` key if set).
- **Generate release keystore** (optional): run once and save the four `RELEASE_*` secrets for a
  permanent key; without them the debug key is used.
- **Build libusque.so**: rebuilds the binary from usque source and opens a PR (enable
  *Settings → Actions → Allow GitHub Actions to create pull requests*).
- Security: CodeQL, gitleaks, Semgrep, OSV-Scanner, dependency review, mobsfscan, detekt
  (see [SECURITY.md](SECURITY.md)).

## 🚀 One-Click Build & Deploy

Automate patch compilation, cache clearing, base APK patching, signing, and device installation:

```bash
./run_pipeline.sh          # Build, patch, sign, install & launch
./run_pipeline.sh --force  # Bypass version compatibility checks (-f)
```

### 🔄 Updating Base APK & Compatibility

When updating `browser_base.apk` or targeting a newer release:
1. **Target Versions**: Update target version strings in [`EdgeCompatibility.kt`](patches/src/main/kotlin/app/morphe/patches/all/misc/EdgeCompatibility.kt).
2. **Clean Build**: Run `./gradlew clean buildAndroid generatePatchesList` to recompile and update metadata.
3. **Readme Sync**: Run `python3 .github/scripts/generate_patches_readme.py teameffort-a11y/morphe-patches main` to synchronize the table above.

## 🤝 Contributing

Contributions and patch suggestions are welcome! Submit an issue or open a pull request.
For creating new patches, see the [Morphe Patches Template](https://github.com/morpheapp/morphe-patches-template).

## 📜 License

Licensed under the [GNU General Public License v3.0](LICENSE), with Section 7 terms:
- **Attribution (7b):** Retain all copyright and author notices.
- **Name Restriction (7c):** Derivative works must not use the name **"Morphe"**.

See [LICENSE](LICENSE) and [NOTICE](NOTICE) for full terms.
