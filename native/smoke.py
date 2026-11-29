"""Operate only the newly installed diagnostic app's own UI; do not approve unrelated prompts."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

ADB = ["adb", "-s", "localhost:54231"]

def adb(*args):
    return subprocess.check_output([*ADB, *args], timeout=25).decode("utf-8", "replace")

def dump():
    adb("shell", "uiautomator", "dump", "/data/local/tmp/vmos_native_probe.xml")
    return ET.fromstring(adb("shell", "cat", "/data/local/tmp/vmos_native_probe.xml"))

def point(node):
    x1,y1,x2,y2=map(int,re.findall(r"\d+",node.attrib["bounds"]))
    return str((x1+x2)//2),str((y1+y2)//2)

def find(root, predicate):
    return next((node for node in root.iter("node") if predicate(node.attrib)),None)

def main():
    try:
        root=dump()
        # Only act when the app's own screen is present.
        if not find(root,lambda a:a.get("package")=="io.vmosbridge.nativeapp"):
            print("NATIVE_UI_NOT_FOREGROUND")
            return
        fields=[n for n in root.iter("node") if n.attrib.get("class")=="android.widget.EditText" and n.attrib.get("package")=="io.vmosbridge.nativeapp"]
        if len(fields)!=3:
            print("NATIVE_UI_FIELDS_UNEXPECTED")
            return
        # Use the known local ADB listener; do not scan other hosts.
        adb("shell","input","tap",*point(fields[2]))
        adb("shell","input","text","5555")
        adb("shell","input","keyevent","4")
        root=dump()
        connect=find(root,lambda a:a.get("package")=="io.vmosbridge.nativeapp" and a.get("text","").upper()=="CONNECT AND TEST SELF ADB")
        if connect is None:
            print("NATIVE_CONNECT_BUTTON_NOT_VISIBLE")
            return
        adb("shell","input","tap",*point(connect))
        time.sleep(12)
        logs=adb("logcat","-d","-s","VmosNative:I")
        for line in logs.splitlines():
            if re.search(r"SELF_ADB_OK|FAILED:|PAIR_OK|LOCAL_.*_PORT_FOUND",line):
                # Identity result contains no credential.
                print(line)
        if "SELF_ADB_OK:" in logs:
            print("NATIVE_SELF_ADB_PASS")
        else:
            print("NATIVE_SELF_ADB_NOT_YET_VERIFIED")
    finally:
        adb("shell","rm","-f","/data/local/tmp/vmos_native_probe.xml")

if __name__=="__main__":
    main()
