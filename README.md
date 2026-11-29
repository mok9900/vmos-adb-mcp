# VMOS ADB MCP

Private OpenAI Tunnel to an authorized VMOS Android instance. No public ADB port.

## Development and testing

Use the MCP integration workflow for a bounded development test. New tools may require refreshing the ChatGPT plugin. Do not run simultaneous tunnel clients using the same tunnel ID. Never put SSH passwords or runtime keys into commits, logs or command arguments.

## Dedicated always-on host

Use a Docker-capable Linux VM or VPS (not GitHub-hosted Actions for permanent hosting). Copy .env.example to .env, set permissions to 600, and fill in your VMOS SSH host/password and OpenAI tunnel ID/runtime key locally. Stop the integration tunnel before deploying.

```sh
cp .env.example .env
chmod 600 .env
# Edit .env securely
docker compose up -d --build
docker compose ps
```

The SSH supervisor retries with a 2–60 second backoff. ADB stays on loopback. Docker restarts the tunnel service when the process exits. Persistent home storage retains ADB keys and SSH known hosts. Initial SSH host key uses trust on first use; verify against the provider when available. VMOS instance and SSH credential expiration still require renewal. No cloud resource is provisioned by this repository.

## Files and APK

Files are restricted to /sdcard/Download/VMOS-MCP; chunk size at most 96 KiB, file size at most 64 MiB. Upload with sequential offsets and verify SHA-256. APK installation requires a supplied file, matching digest and explicit confirmation; no automatic third-party APK download.

## Korean / Unicode input

ASCII works without extra apps. Unicode requires an explicitly installed and selected ADB Keyboard IME. See https://github.com/senzhk/ADBKeyBoard and https://f-droid.org/en/packages/com.android.adbkeyboard/. Use only a trusted compatible APK that supports ADB_INPUT_B64; switch back to your normal keyboard when finished. Do not use the optional IME for passwords or sensitive text. Check keyboard_status before testing. Actual Unicode insertion depends on the installed keyboard and focused input field.

## Verification

CI checks MCP discovery, device info, screen capture, ADB reconnect status and a chunked UTF-8 file round trip. It does not install APKs or change the active keyboard automatically.
