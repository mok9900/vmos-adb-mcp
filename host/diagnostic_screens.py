"""Record only disposable Android 11 fixtures. Never launch a network probe."""
import re
import subprocess
import sys
from pathlib import Path
from xml.etree import ElementTree as ET

CONNECT = "io.vmosbridge.host"
NETWORK = "io.vmosbridge.proxy"
ADB = ("adb", "-s", "emulator-5554")

def shell(*argv):
    return subprocess.check_output([*ADB, "shell", *argv], text=True, timeout=25).strip()

def launch(package):
    shell("am", "force-stop", package)
    assert "Status: ok" in shell("am", "start", "-W", "-n", package + "/.MainActivity")

def nodes(package):
    file = "/sdcard/diagnostics-fixture.xml"
    shell("uiautomator","dump",file)
    root = ET.fromstring(shell("cat",file))
    return [n.attrib for n in root.iter("node") if n.get("package")==package]

def find(package, label, scroll=False):
    for _ in range(6):
        group = nodes(package)
        found = [n for n in group if n.get("text")==label]
        if len(found)==1:
            return found[0],group
        if scroll:
            shell("input","swipe",str(width//2),str(height*4//5),str(width//2),str(height//3),"350")
    raise AssertionError("Expected UI control missing: " + label)

def tap(node):
    assert node["enabled"]=="true" and node["clickable"]=="true"
    x,y,r,b=map(int,re.findall(r"\d+",node["bounds"]))
    assert 0<=x<r<=width and 0<=y<b<=height
    shell("input","tap",str((x+r)//2),str((y+b)//2))

def capture(name):
    data=subprocess.check_output([*ADB,"exec-out","screencap","-p"],timeout=25)
    assert data.startswith(bytes.fromhex("89504e470d0a1a0a"))
    (out/(name+".png")).write_bytes(data)

if __name__=="__main__":
    out=Path(sys.argv[1])
    assert shell("getprop","ro.kernel.qemu")=="1"
    assert shell("getprop","ro.build.version.sdk")=="30"
    width,height=map(int,re.findall(r"(\d+)x(\d+)",shell("wm","size"))[-1])
    launch(CONNECT)
    tap(find(CONNECT,"기기 진단 · ADB / Logcat / TCP",True)[0])
    _, group=find(CONNECT,"ADB Shell")
    assert any(n["text"]=="진단 명령 실행" for n in group)
    # The console uses FLAG_SECURE. Capture its public menu after leaving.
    find(CONNECT,"Logcat",True)
    find(CONNECT,"TCP 연결",True)
    shell("input","keyevent","BACK")
    find(CONNECT,"기기 진단 · ADB / Logcat / TCP",True)
    capture("connect-diagnostics")
    launch(NETWORK)
    button,group=find(NETWORK,"외부 IPv4 비교",True)
    capture("network-home")
    tap(button)
    cancel,group=find(NETWORK,"취소")
    assert any("api.ipify.org" in n.get("text","") for n in group)
    capture("network-ip-consent")
    tap(cancel)
    find(NETWORK,"외부 IPv4 비교",True)
    assert not re.search(r"\binet 10\.77\.0\.2/32\b",shell("ip","-4","addr","show"))
    print("DIAGNOSTIC_SCREENS_AND_IP_CONSENT_CANCEL_PASS")
