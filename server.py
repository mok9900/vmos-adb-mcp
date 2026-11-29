"""MCP adapter for one authorized Android device, over stdio only."""
import os
import re
import shlex
import subprocess

from mcp.server.fastmcp import FastMCP, Image

mcp = FastMCP("VMOS Android")
SERIAL = os.environ.get("ADB_SERIAL", "localhost:54231")

def adb(*args: str, binary: bool = False):
    result = subprocess.run(
        ["adb", "-s", SERIAL, *args], capture_output=True,
        timeout=20, check=False
    )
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
    """Type printable ASCII text into the focused Android field."""
    if len(value) > 300 or any(not 32 <= ord(c) <= 126 for c in value):
        raise ValueError("Use up to 300 printable ASCII characters")
    return shell("input", "text", value.replace(" ", "%s")) or "Typed"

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

if __name__ == "__main__":
    mcp.run(transport="stdio")
