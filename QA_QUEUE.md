# VMOS verification queue

Scope: build and test in `fix/apk-build-provenance`. Keep production packages, app data, tunnel, credentials and VPN untouched while verifying.

| State | Task | Evidence / gate |
|---|---|---|
| DONE | Local proxy handshake regression | Run 50710346789; HTTP 407, truncated headers, SOCKS5 rejection and TLS-stage distinction. |
| DONE | Fail closed on mismatched APK signer | Run 50710346789; four dry-run deployment tests, no uninstall allowed. |
| IN PROGRESS | Build read-only package identity in app and MCP | Require branch CI green and tests for allowlist, digest and missing signer. |
| BLOCKED | Compare the currently installed app with candidate APK | Needs an authorized installed-package readback path. An older GitHub artifact is not installed-device proof. |
| BLOCKED | Expose new tool in private VMOSADB | App-backed manifest does not configure MCP tools. Needs connector-side discovery/refresh after the correct backend is reachable. |
| BLOCKED | Production update | Only after verified same signing identity, or a separately proved data-preserving migration. Never uninstall the active apps. |
| BLOCKED | Live app routing, system-wide policy, reconnect tests | Require a disposable instance or an independently verified non-disruptive test path. Existing tests do not prove live HTTPS or VPN routing. |

On each resumption, check the latest branch run, then re-evaluate only gates with new evidence. No endless retries. If the connector and production signing gates do not change after three scheduled checks, stop the scheduled work. Keep provider credentials and live endpoint details out of this file.
