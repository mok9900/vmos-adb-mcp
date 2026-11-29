"""MCP adapter for one authorized Android device, over stdio only."""
import os
import base64
import hashlib
import tempfile
import threading
from pathlib import Path
import re
import shlex
import subprocess

from mcp.server.fastmcp import FastMCP, Image

mcp = FastMCP("VMOS Android")
SERIAL = os.environ.get("ADB_SERIAL", "localhost:54231")
LOCK = threading.RLock()
TRANSFER = "/sdcard/Download/VMOS-MCP"
MAX_CHUNK = 96 * 1024
MAX_FILE = 64 * 1024 * 1024

def run_adb(*args: str, timeout: int = 20):
    return subprocess.run(["adb", *args], capture_output=True, timeout=timeout)

def ensure_connected():
    state = run_adb("-s", SERIAL, "get-state", timeout=5)
    if state.stdout.strip() == b"device":
        return
    run_adb("connect", SERIAL, timeout=10)
    state = run_adb("-s", SERIAL, "get-state", timeout=5)
    if state.stdout.strip() != b"device":
        raise RuntimeError("ADB unavailable; bridge supervisor is reconnecting")

def adb(*args: str, binary: bool = False, timeout: int = 20):
    with LOCK:
        ensure_connected()
        result = run_adb("-s", SERIAL, *args, timeout=timeout)
        if result.returncode:
            raise RuntimeError(result.stderr.decode(errors="replace")[:1000])
        return result.stdout if binary else result.stdout.decode(errors="replace").strip()

def shell(*args: str):
    return adb("shell", shlex.join(args))

@mcp.tool()
def device_info() -> dict:
    """Read the connected VMOS Android version, model and screen dimensions."""
    return {
        "state": adb("get-state"),
        "android": shell("getprop", "ro.build.version.release"),
        "model": shell("getprop", "ro.product.model"),
        "display": shell("wm", "size"),
    }

@mcp.tool()
def screenshot() -> Image:
    """Capture the current authorized Android screen."""
    data = adb("exec-out", "screencap", "-p", binary=True)
    if not data.startswith(b"\x89PNG\r\n\x1a\n"):
        raise RuntimeError("ADB did not return PNG")
    return Image(data=data, format="png")

def coordinate(value: int) -> str:
    if not 0 <= value <= 10000:
        raise ValueError("Coordinate out of range")
    return str(value)

@mcp.tool()
def tap(x: int, y: int) -> str:
    """Tap an Android screen coordinate."""
    return shell("input", "tap", coordinate(x), coordinate(y)) or "Tapped"

@mcp.tool()
def swipe(x1: int, y1: int, x2: int, y2: int, duration_ms: int = 350) -> str:
    """Swipe between two Android screen coordinates."""
    if not 50 <= duration_ms <= 5000:
        raise ValueError("Duration must be 50-5000 ms")
    return shell("input", "swipe", *(coordinate(v) for v in (x1,y1,x2,y2)), str(duration_ms)) or "Swiped"

@mcp.tool()
def input_text(value: str) -> str:
    """Type ASCII, or Unicode with an explicitly installed and selected ADB Keyboard IME."""
    if not value or len(value) > 300 or any(ord(c) < 32 for c in value):
        raise ValueError("Use 1-300 printable characters")
    if all(32 <= ord(c) <= 126 for c in value) and "%s" not in value:
        return shell("input", "text", value.replace(" ", "%s")) or "Typed"
    ime = shell("settings", "get", "secure", "default_input_method")
    if ime != "com.android.adbkeyboard/.AdbIME":
        raise RuntimeError("Unicode requires ADB Keyboard installed and selected; run keyboard_status")
    encoded = base64.b64encode(value.encode("utf-8")).decode("ascii")
    return shell("am", "broadcast", "-a", "ADB_INPUT_B64", "-p", "com.android.adbkeyboard", "--es", "msg", encoded)

@mcp.tool()
def keyboard_status() -> dict:
    """Check whether the optional Unicode input keyboard is installed and active."""
    return {"selected": shell("settings", "get", "secure", "default_input_method"),
            "installed": "package:" in shell("pm", "list", "packages", "com.android.adbkeyboard")}

@mcp.tool()
def reconnect() -> dict:
    """Check or re-establish the ADB link to the configured VMOS device."""
    with LOCK:
        ensure_connected()
        return {"state": "device", "serial": SERIAL}

@mcp.tool()
def navigation(key: str) -> str:
    """Send HOME, BACK, ENTER, APP_SWITCH or ESCAPE."""
    allowed = {"HOME", "BACK", "ENTER", "APP_SWITCH", "ESCAPE"}
    if key not in allowed:
        raise ValueError("Unsupported navigation key")
    return shell("input", "keyevent", "KEYCODE_" + key) or "Sent"

@mcp.tool()
def list_apps() -> str:
    """List third-party Android package names."""
    return shell("pm", "list", "packages", "-3")

@mcp.tool()
def launch_app(package: str) -> str:
    """Launch the specified installed Android application."""
    if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+", package):
        raise ValueError("Invalid package name")
    return shell("monkey", "-p", package, "-c", "android.intent.category.LAUNCHER", "1")

@mcp.tool()
def ui_dump() -> str:
    """Inspect visible Android UI hierarchy and accessibility labels."""
    path = "/data/local/tmp/vmos_mcp_ui.xml"
    try:
        shell("uiautomator", "dump", path)
        return shell("cat", path)[:60000]
    finally:
        shell("rm", "-f", path)

def transfer_path(name: str) -> str:
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,127}", name) or ".." in name:
        raise ValueError("Use a simple filename, not a path")
    return TRANSFER + "/" + name

def size_of(path: str) -> int:
    value = shell("stat", "-c", "%s", path)
    return int(value)

@mcp.tool()
def list_files() -> str:
    """List files in the dedicated Download/VMOS-MCP transfer folder."""
    shell("mkdir", "-p", TRANSFER)
    return shell("ls", "-l", TRANSFER)

@mcp.tool()
def push_file(name: str, data_b64: str, offset: int = 0) -> dict:
    """Upload a base64 chunk (max 96 KiB); offset zero creates a new file, later chunks must match current size."""
    path = transfer_path(name)
    if offset < 0 or offset > MAX_FILE:
        raise ValueError("Invalid offset")
    if len(data_b64) > 4 * ((MAX_CHUNK + 2) // 3):
        raise ValueError("Chunk too large")
    data = base64.b64decode(data_b64, validate=True)
    if not data or len(data) > MAX_CHUNK or offset + len(data) > MAX_FILE:
        raise ValueError("Invalid chunk size")
    with LOCK, tempfile.TemporaryDirectory() as directory:
        shell("mkdir", "-p", TRANSFER)
        # Stage each chunk on the device, not as a shell argument.
        local = Path(directory) / "chunk"
        local.write_bytes(data)
        remote = "/data/local/tmp/vmos-mcp-" + os.urandom(12).hex()
        try:
            adb("push", str(local), remote)
            if offset == 0:
                # Refuse overwrite; prevents silent replacement of existing files.
                shell("sh", "-c", "set -C; cat " + shlex.quote(remote) + " > " + shlex.quote(path))
            else:
                if size_of(path) != offset:
                    raise ValueError("Offset does not match existing file length")
                shell("sh", "-c", "cat " + shlex.quote(remote) + " >> " + shlex.quote(path))
            actual = size_of(path)
            if actual != offset + len(data):
                raise RuntimeError("Transfer size mismatch")
            return {"name": name, "next_offset": actual, "chunk_sha256": hashlib.sha256(data).hexdigest()}
        finally:
            shell("rm", "-f", remote)

@mcp.tool()
def pull_file(name: str, offset: int = 0, length: int = 65536) -> dict:
    """Read up to 96 KiB from a file in the dedicated transfer folder as base64."""
    path = transfer_path(name)
    if not 0 <= offset <= MAX_FILE or not 1 <= length <= MAX_CHUNK:
        raise ValueError("Invalid range")
    with LOCK:
        total = size_of(path)
        if total > MAX_FILE or offset > total:
            raise ValueError("File too large or offset exceeds file size")
        # adb pull avoids vendor-specific exec-out and toybox dd behavior.
        with tempfile.TemporaryDirectory() as directory:
            local = Path(directory) / "download"
            adb("pull", path, str(local), timeout=120)
            if local.stat().st_size != total:
                raise RuntimeError("Transfer file changed")
            with local.open("rb") as f:
                f.seek(offset)
                data = f.read(length)
        if len(data) != min(length, total - offset):
            raise RuntimeError("Transfer read length mismatch")
        return {"name": name, "offset": offset, "next_offset": offset + len(data),
                "size": total, "eof": offset + len(data) == total,
                "data_b64": base64.b64encode(data).decode("ascii")}

@mcp.tool()
def file_sha256(name: str) -> str:
    """Compute SHA-256 of a transferred file for integrity verification."""
    return shell("sha256sum", transfer_path(name)).split()[0]

@mcp.tool()
def install_apk(name: str, sha256: str, confirm: bool = False) -> str:
    """Install an explicitly approved APK in the transfer folder, matching its SHA-256. No external downloads."""
    if not confirm or not name.lower().endswith(".apk") or not re.fullmatch(r"[0-9a-fA-F]{64}", sha256):
        raise ValueError("APK filename, expected SHA-256 and explicit confirmation are required")
    path = transfer_path(name)
    with LOCK:
        if file_sha256(name) != sha256.lower():
            raise ValueError("APK hash mismatch")
        with tempfile.TemporaryDirectory() as directory:
            local = Path(directory) / "approved.apk"
            adb("pull", path, str(local), timeout=120)
            if hashlib.sha256(local.read_bytes()).hexdigest() != sha256.lower():
                raise RuntimeError("APK changed during transfer")
            return adb("install", str(local), timeout=120)

if __name__ == "__main__":
    mcp.run(transport="stdio")
