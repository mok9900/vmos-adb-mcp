"""Local MCP integration test over an ephemeral ADB forward, never print URL/key."""
import base64, hashlib, json, os, pathlib, re, subprocess, tempfile, time, urllib.request, urllib.parse, uuid, xml.etree.ElementTree as ET
ADB=["adb","-s","localhost:54231"]
PKG="io.vmosbridge.host"
def adb(*args):
    return subprocess.check_output([*ADB,*args],timeout=45).decode("utf-8","replace").strip()
def shell(cmd):return adb("shell",cmd)
def dump():
    for _ in range(3):
        try:
            shell("rm -f /data/local/tmp/vmos_extended_ui.xml")
            adb("shell","uiautomator","dump","/data/local/tmp/vmos_extended_ui.xml")
            return ET.fromstring(adb("shell","cat","/data/local/tmp/vmos_extended_ui.xml"))
        except Exception:time.sleep(1)
    raise RuntimeError("UI dump unavailable")
def find(root,label):return next((n for n in root.iter("node") if n.attrib.get("text")==label and n.attrib.get("package")==PKG),None)
def tap(n):
    x,y,z,w=map(int,re.findall(r"\d+",n.attrib["bounds"]))
    adb("shell","input","tap",str((x+z)//2),str((y+w)//2))
def rpc(method,params=None):
    payload=json.dumps({"jsonrpc":"2.0","id":1,"method":method,"params":params or {}}).encode()
    req=urllib.request.Request(url,payload,{"Content-Type":"application/json","Accept":"application/json, text/event-stream"})
    with urllib.request.urlopen(req,timeout=100) as res: result=json.load(res)
    if "error" in result or result.get("result",{}).get("isError"):raise RuntimeError("RPC failed: "+str(params.get("name") if params else method))
    return result["result"]
def call(tool_name,**args):return rpc("tools/call",{"name":tool_name,"arguments":args})["content"][0]["text"]
name="probe-"+uuid.uuid4().hex+".txt";apkname="probe-"+uuid.uuid4().hex+".apk";local=None;old=None;fixture_installed=False
try:
    endpoint=urllib.parse.urlsplit(shell("run-as "+PKG+" cat files/extended-test-endpoint"))
    assert endpoint.hostname=="127.0.0.1" and endpoint.port
    local=adb("forward","tcp:0",f"tcp:{endpoint.port}")
    url="http://127.0.0.1:"+local+endpoint.path
    names={v["name"] for v in rpc("tools/list")["tools"]}
    assert {"keyboard_select","keyboard_status","push_file","pull_file","file_sha256","publish_file","import_file","install_apk"}<=names
    print("EXTENDED_TOOL_DISCOVERY_PASS",len(names))
    payload=("VMOS native transfer test: 한글\n"*3000).encode()
    for off in range(0,len(payload),32768):
        got=json.loads(call("push_file",name=name,data_b64=base64.b64encode(payload[off:off+32768]).decode(),offset=off))
        assert got["next_offset"]==min(off+32768,len(payload))
    digest=hashlib.sha256(payload).hexdigest()
    assert call("file_sha256",name=name)==digest
    data=b""
    while len(data)<len(payload):
        item=json.loads(call("pull_file",name=name,offset=len(data),length=32768))
        data+=base64.b64decode(item["data_b64"])
    assert data==payload and name in call("list_files")
    print("NATIVE_FILE_ROUNDTRIP_PASS")
    assert call("publish_file",name=name).endswith("/"+name)
    shell("run-as "+PKG+" rm files/transfers/"+name)
    assert json.loads(call("import_file",name=name))["sha256"]==digest
    assert call("file_sha256",name=name)==digest
    print("NATIVE_ADB_SYNC_ROUNDTRIP_PASS")
    # Generate a harmless, uniquely scoped manifest-only test APK, not a third-party download.
    with tempfile.TemporaryDirectory() as temp:
        p=pathlib.Path(temp);sdk=pathlib.Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
        bt=sorted((sdk/"build-tools").iterdir(),reverse=True)
        tools=next(x for x in bt if (x/"aapt2").is_file() and (x/"apksigner").is_file())
        manifest=p/"AndroidManifest.xml"
        manifest.write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="io.vmosbridge.fixture"><uses-sdk android:minSdkVersion="30" android:targetSdkVersion="30"/><application android:label="VMOS test fixture" android:hasCode="false"/></manifest>')
        subprocess.run([str(tools/"aapt2"),"link","-o",str(p/"unsigned.apk"),"--manifest",str(manifest),"-I",str(sdk/"platforms/android-35/android.jar")],check=True)
        ks=p/"fixture.jks"
        subprocess.run(["keytool","-genkeypair","-alias","fixture","-keyalg","RSA","-keysize","2048","-validity","30","-dname","CN=VMOS Test","-keystore",str(ks),"-storepass","test-only-123","-keypass","test-only-123"],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        subprocess.run([str(tools/"apksigner"),"sign","--ks",str(ks),"--ks-pass","pass:test-only-123","--key-pass","pass:test-only-123","--out",str(p/"fixture.apk"),str(p/"unsigned.apk")],check=True)
        assert "package:" not in shell("pm list packages io.vmosbridge.fixture")
        binary=(p/"fixture.apk").read_bytes()
        for off in range(0,len(binary),32768):call("push_file",name=apkname,data_b64=base64.b64encode(binary[off:off+32768]).decode(),offset=off)
        assert "Success" in call("install_apk",name=apkname,sha256=hashlib.sha256(binary).hexdigest(),confirm=True)
        fixture_installed=True
        assert "package:io.vmosbridge.fixture" in shell("pm list packages io.vmosbridge.fixture")
        print("NATIVE_APK_INSTALL_PASS")
    old=json.loads(call("keyboard_status"))["selected"]
    call("keyboard_select",mode="enable",confirm=True)
    assert json.loads(call("keyboard_status"))["selected"]==PKG+"/.HostIme"
    adb("shell","am","start","-W","-n",PKG+"/.MainActivity")
    time.sleep(1)
    n=None
    for _ in range(5):
        n=find(dump(),"입력 테스트")
        if n is not None:break
        adb("shell","input","swipe","350","1050","350","350","350");time.sleep(.6)
    assert n is not None,"Input test menu not visible"
    tap(n);time.sleep(.5)
    root=dump()
    field=next((n for n in root.iter("node") if n.attrib.get("class")=="android.widget.EditText" and n.attrib.get("package")==PKG),None)
    assert field is not None
    tap(field);time.sleep(2)
    call("input_text",value="한글 입력 검증")
    assert find(dump(),"한글 입력 검증") is not None
    print("NATIVE_KOREAN_INPUT_PASS")
    adb("shell","input","keyevent","4");adb("shell","input","keyevent","4")
finally:
    if old and old!=PKG+"/.HostIme":
        try:call("keyboard_select",mode="restore",confirm=True)
        except Exception:shell("ime set "+old) if re.fullmatch(r"[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+",old) else None
    if fixture_installed:adb("uninstall","io.vmosbridge.fixture")
    for f in (name,apkname):
        try:shell("run-as "+PKG+" rm -f files/transfers/"+f)
        except Exception:pass
    try:shell("rm -f /sdcard/Download/VMOS-MCP/"+name+" /data/local/tmp/vmos_extended_ui.xml")
    except Exception:pass
    try:shell("run-as "+PKG+" rm -f files/extended-test-enabled files/extended-test-endpoint")
    except Exception:pass
    if local:adb("forward","--remove","tcp:"+local)
