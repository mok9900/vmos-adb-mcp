import re, subprocess, time, xml.etree.ElementTree as ET
ADB=["adb","-s","localhost:54231"]
def adb(*args):return subprocess.check_output([*ADB,*args],timeout=25).decode("utf-8","replace")
def dump():
    adb("shell","uiautomator","dump","/data/local/tmp/vmos_host_test.xml")
    return ET.fromstring(adb("shell","cat","/data/local/tmp/vmos_host_test.xml"))
def find(root,label):return next((n for n in root.iter("node") if n.attrib.get("text")==label and n.attrib.get("package")=="io.vmosbridge.host"),None)
def tap(n):
    x,y,z,w=map(int,re.findall(r"\d+",n.attrib["bounds"]))
    adb("shell","input","tap",str((x+z)//2),str((y+w)//2))
try:
    time.sleep(2)
    node=None
    for _ in range(5):
        node=find(dump(),"고급 설정 열기")
        if node is not None:break
        adb("shell","input","swipe","350","1050","350","350","350")
        time.sleep(.5)
    assert node is not None,"Settings button not visible"
    tap(node);time.sleep(1)
    root=dump()
    assert find(root,"고급 설정") is not None,"Settings dialog did not open"
    assert find(root,"터널 실행용 API 키") is not None,"Settings field not visible"
    close=find(root,"닫기")
    assert close is not None,"Close button missing"
    print("KOREAN_SETTINGS_DIALOG_PASS")
    tap(close)
finally:
    adb("shell","rm","-f","/data/local/tmp/vmos_host_test.xml")
