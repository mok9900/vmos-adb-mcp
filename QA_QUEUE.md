# VMOS verification queue

Scope: build and test in `fix/apk-build-provenance`. Keep production packages, app data, tunnel, credentials and VPN untouched while verifying.

| State | Task | Evidence / gate |
|---|---|---|
| DONE | Local proxy handshake regression | Run 50710346789; HTTP 407, truncated headers, SOCKS5 rejection and TLS-stage distinction. |
| DONE | Fail closed on mismatched APK signer | Run 50710346789; four dry-run deployment tests, no uninstall allowed. |
| DONE | Build read-only package identity in app and MCP | Run 50711053040 passed allowlist, digest and missing-signer tests. No live plugin change. |
| DONE | Build independent signing inspector | Run 50711053040 verified the separate `io.vmosbridge.inspect` package, APK signature, and absence of network/install/broad-query permissions. |
| IN PROGRESS | Execute standalone inspector and data retention on disposable Android | Run 50715411747 attempts real package signer readback and same-key data preservation on an isolated Android 11 emulator. Prior attempt: runner AVD metadata directory mismatch (confirmed in emulator log), corrected in e4ba1f0a. No operator device touched. |
| BLOCKED | Run inspector on the operating cloud phone | Needs normal Android package installation via an approved transfer path. Do not replace either already installed application; no live signer is claimed. |
| BLOCKED | Compare the currently installed app with candidate APK | Needs an authorized installed-package readback path. An older GitHub artifact is not installed-device proof. |
| BLOCKED | Expose new tool in private VMOSADB | App-backed manifest does not configure MCP tools. Needs connector-side discovery/refresh after the correct backend is reachable. |
| BLOCKED | Production update | Only after verified same signing identity, or a separately proved data-preserving migration. Never uninstall the active apps. |
| BLOCKED | Live app routing, system-wide policy, reconnect tests | Require a disposable instance or an independently verified non-disruptive test path. Existing tests do not prove live HTTPS or VPN routing. |

On each resumption, check the latest branch run, then re-evaluate only gates with new evidence. Do not repeat failures without new evidence. If the connector and production signing gates do not change keep checking quietly at the saved interval while continuing independent safe work. Stop only on completion, an explicit user stop, or platform/permission constraints that block all supported continuation. Keep provider credentials and live endpoint details out of this file.
