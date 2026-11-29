# Security policy

## Reporting a vulnerability

Please **do not open a public issue** for security problems. Report privately through
GitHub: **Security → Report a vulnerability** on this repository. Include the patches
version, Edge version, Android version and steps to reproduce. Logs must not contain your
WARP or WireGuard keys (the VPN log never writes them).

## Scope

In scope: the patches, the "In-browser VPN" extension code that runs inside Edge, the
bundled `libusque.so` (built by `.github/workflows/build-libusque.yml`), release signing
and the CI workflows.

Out of scope: Microsoft Edge itself, Cloudflare WARP, WireGuard servers you configure, and
issues that need a rooted or already compromised device.

## How the browser VPN protects keys and traffic

- WARP identities and `wg0.conf` are sealed with AES-256-GCM under a non-exportable Android
  Keystore key (StrongBox/TEE where available), with the file name as associated data.
  They reach `libusque.so` through stdin (`--secrets-stdin`), never argv or plain files;
  editors show keys as `(hidden)`. Keys are not unsealed while a debugger is attached.
- `libusque.so` is SHA-256 pinned at patch time; the extension refuses any other binary.
- The SOCKS port binds to `127.0.0.1` on a random per-install port.
- Fail-closed: when the VPN is on, Chromium has one fixed proxy and no direct fallback;
  local DNS, QUIC and non-proxied WebRTC UDP are disabled; Edge's Java-side requests use
  the same proxy.

## CI security checks

CodeQL (Java/Kotlin and workflows), gitleaks over the full history, Semgrep (public rules
plus `.semgrep/`), OSV-Scanner, dependency review, mobsfscan, detekt, and SHA-pinned actions
kept current by Dependabot. Ported from rethink-app-masque.
