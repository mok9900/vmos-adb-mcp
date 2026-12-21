# VMOS verification queue

Scope: build and test in `fix/apk-build-provenance`. Keep production packages, app data, tunnel, credentials and VPN untouched while verifying.

| State | Task | Evidence / gate |
|---|---|---|
| DONE | Local proxy handshake regression | Run 50710346789; HTTP 407, truncated headers, SOCKS5 rejection and TLS-stage distinction. |
| DONE | Fail closed on mismatched APK signer | Run 50710346789; four dry-run deployment tests, no uninstall allowed. |
| DONE | Build read-only package identity in app and MCP | Run 50711053040 passed allowlist, digest and missing-signer tests. No live plugin change. |
| DONE | Build independent signing inspector | Run 50711053040 verified the separate `io.vmosbridge.inspect` package, APK signature, and absence of network/install/broad-query permissions. |
| DONE | Execute standalone inspector and data retention on disposable Android | Run 50715411747: Android 11 verified two fixture signer records; same signer update preserved a sentinel, mismatched update rejected and sentinel still present. This is not production VMOS. |
| DONE | Event-driven fixture evidence gate | Run 50716486119: emulator passed; evidence job automatically started 5 seconds later, accepted Android version 1→2 and two independent signer records, rejected a changed data-retention marker. Readiness artifact 17402134200 never authorizes production. |
| DONE | Latest candidate APK build recheck | Run 50716691408: both APKs compiled, embedded revision verification passed, and four device-free deployment policy tests passed. Nothing was deployed. |
| DONE | Independent evidence-policy tests | Run 50716691484 passed five cases including stale builds, reinstall without upgrade, missing data and duplicate fixture signing identity. |
| BLOCKED | Run inspector on the operating cloud phone | Needs normal Android package installation via an approved transfer path. Do not replace either already installed application; no live signer is claimed. |
| BLOCKED | Compare the currently installed app with candidate APK | Needs an authorized installed-package readback path. An older GitHub artifact is not installed-device proof. |
| BLOCKED | Expose new tool in private VMOSADB | App-backed manifest does not configure MCP tools. Needs connector-side discovery/refresh after the correct backend is reachable. |
| DONE | Isolated two-package deployment failure test | Run 50725019501, commit 46fb27e53d90026718d7c6dea9f5f11002b986d8: stock Android 11 rejected the proxy wrong-signer bundle and kept both at v1 with both data markers; matching signers advanced both to v2 with the same markers. Raw artifact 17406700013. This does not exercise the current production deployment script or authorize it. |
| DONE | Independent gate for atomic evidence | Run 50735822870 passed both jobs. The Android 11 fixture kept both apps at v1 after the rejected parent and preserved both data markers on successful v1→v2. The downstream job rejected a tampered record claiming only one package advanced. Raw evidence artifact 17410123505; readiness artifact 17410806334 remains fixture-only. |
| DONE | Atomic deployment script candidate | Source aacca66e04fc7e19acd91b4f6a13252f19db1225: run 50737254257 imported actual Python install_pair on disposable Android 11; rejected pair stayed v1/v1 with both data markers, valid pair advanced v2/v2 with both markers, and downstream rejected synthetic partial advancement. Run 50737254159 passed six device-free tests and APK provenance. Zero production changes. |
| BLOCKED | Production update | Only after verified same signing identity, or a separately proved data-preserving migration. Never uninstall the active apps. |
| BLOCKED | Live app routing, system-wide policy, reconnect tests | Require a disposable instance or an independently verified non-disruptive test path. Existing tests do not prove live HTTPS or VPN routing. |

On each resumption, check the latest branch run and select feasible pending work. The evidence job starts automatically when the emulator job succeeds. Dot connector discovery currently offers only GitHub pull-request events, not Actions completion events; its saved task is a fallback, not the primary CI runner. Do not repeat failures without new evidence. If the connector and production signing gates do not change keep checking quietly at the saved interval while continuing independent safe work. Stop only on completion, an explicit user stop, or platform/permission constraints that block all supported continuation. Keep provider credentials and live endpoint details out of this file.
