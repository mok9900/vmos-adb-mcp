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
| RUNNING | Independent gate for atomic evidence | Run 50732002567 showed both child APK streams succeeded, parent commit returned generic Failure [0] and both device packages retained v1 and data. An exact-signature error requirement incorrectly prevented the positive control; change 979054a1a1426a2a80e808176b16a0fd9a1d96e6 adds a separate single-package wrong-signature control, still requires rejected parent plus both intact, and requires a subsequent successful matching-signer transaction. The downstream check distinguishes these signals and rejects synthetic one-sided advancement. Verify both jobs associated with this commit; skip invalid workflow 50735777769 (obsolete quoting error). Earlier single successful run remains valid. Production remains blocked. |
| BLOCKED | Production update | Only after verified same signing identity, or a separately proved data-preserving migration. Never uninstall the active apps. |
| BLOCKED | Live app routing, system-wide policy, reconnect tests | Require a disposable instance or an independently verified non-disruptive test path. Existing tests do not prove live HTTPS or VPN routing. |

On each resumption, check the latest branch run and select feasible pending work. The evidence job starts automatically when the emulator job succeeds. Dot connector discovery currently offers only GitHub pull-request events, not Actions completion events; its saved task is a fallback, not the primary CI runner. Do not repeat failures without new evidence. If the connector and production signing gates do not change keep checking quietly at the saved interval while continuing independent safe work. Stop only on completion, an explicit user stop, or platform/permission constraints that block all supported continuation. Keep provider credentials and live endpoint details out of this file.
