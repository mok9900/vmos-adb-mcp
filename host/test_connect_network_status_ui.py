"""Exercise the actual Connect Network status dialog on the disposable AVD."""
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

PKG = "io.vmosbridge.host"
MESSAGES = {
    "denied": "VMOS Network의 권한이 거부되어 상태를 읽을 수 없습니다.",
    "absent": "VMOS Network 앱을 찾지 못했습니다.",
    "allowed": "프록시 설정: 미설정",
}

def shell(*args):
    return subprocess.check_output(
        ["adb", "-s", "emulator-5554", "shell", *args], text=True, timeout=25,
    ).strip()

def snapshot():
    dest = "/sdcard/fixture-connect-network-status.xml"
    shell("uiautomator", "dump", dest)
    raw = shell("cat", dest)
    app_nodes = [n.attrib for n in ET.fromstring(raw).iter("node") if n.get("package") == PKG]
    return raw, app_nodes

def main(case, output):
    assert shell("getprop", "ro.kernel.qemu") == "1"
    assert shell("getprop", "ro.build.version.sdk") == "30"
    shell("am", "force-stop", PKG)
    assert "Status: ok" in shell("am", "start", "-W", "-n", PKG + "/.MainActivity")
    w, h = map(int, re.findall(r"(\d+)x(\d+)", shell("wm", "size"))[-1])
    row = None
    for _ in range(5):
        _, ns = snapshot()
        row = next((n for n in ns if n.get("text") == "Network 상태" and n.get("clickable") == "true"), None)
        if row is not None:
            break
        shell("input", "swipe", str(w//2), str(h*4//5), str(w//2), str(h//3), "350")
    assert row, "Missing Network status button"
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", row["bounds"]))
    shell("input", "tap", str((x1+x2)//2), str((y1+y2)//2))
    for _ in range(4):
        raw, ns = snapshot()
        matching = next((n["text"] for n in ns if MESSAGES[case] in (n.get("text") or "")), None)
        if matching:
            break
    else:
        raise AssertionError(f"Network dialog failed to report {case}")
    if case == "allowed":
        assert "실행 상태: 중지됨" in matching and "적용 범위: 선택 앱" in matching
        assert "실제 데이터 전송 성공을 뜻하지 않습니다" in matching
    else:
        assert "실행 상태: 실행 중" not in raw
    Path(output).write_text(raw, encoding="utf-8")
    print("CONNECT_NETWORK_STATUS_UI_" + case.upper() + "_PASS")

if __name__ == "__main__":
    main(*sys.argv[1:])
