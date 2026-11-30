"""Read-only proxy integration and protected-package refusal. No VPN is enabled."""
import json, subprocess, urllib.parse, urllib.request
ADB=["adb","-s","localhost:54231"]
PKG="io.vmosbridge.host"
def adb(*args):return subprocess.check_output([*ADB,*args],timeout=30).decode().strip()
def shell(cmd):return adb("shell",cmd)
port=None
try:
    ep=urllib.parse.urlsplit(shell("run-as "+PKG+" cat files/extended-test-endpoint"))
    assert ep.hostname=="127.0.0.1" and ep.port
    port=adb("forward","tcp:0","tcp:"+str(ep.port))
    url="http://127.0.0.1:"+port+ep.path
    def rpc(method,params=None):
        req=urllib.request.Request(url,json.dumps({"jsonrpc":"2.0","id":1,"method":method,"params":params or {}}).encode(),{"Content-Type":"application/json","Accept":"application/json, text/event-stream"})
        with urllib.request.urlopen(req,timeout=20) as response: return json.load(response)["result"]
    def call(name,**args):
        r=rpc("tools/call",{"name":name,"arguments":args})
        return json.loads(r["content"][0]["text"]),bool(r.get("isError"))
    names={x["name"] for x in rpc("tools/list")["tools"]}
    assert {"proxy_status","proxy_list_apps","proxy_set_app","proxy_set_enabled"}<=names
    print("PROXY_MCP_DISCOVERY_PASS",len(names))
    import base64, struct
    desc=next(v for v in rpc("tools/list")["tools"] if v["name"]=="screenshot")
    uri=desc["_meta"]["ui"]["resourceUri"]
    assert any(v["uri"]==uri for v in rpc("resources/list")["resources"])
    page=rpc("resources/read",{"uri":uri})["contents"][0]
    assert page["mimeType"]=="text/html;profile=mcp-app" and "PNG 다운로드" in page["text"]
    shot=rpc("tools/call",{"name":"screenshot","arguments":{}})
    assert not shot.get("isError")
    img=next(v for v in shot["content"] if v["type"]=="image")
    raw=base64.b64decode(img["data"],validate=True)
    assert raw[:8]==b"\x89PNG\r\n\x1a\n"
    info=shot["structuredContent"]
    assert len(raw)==info["size_bytes"] and struct.unpack(">II",raw[16:24])==(info["width"],info["height"])
    assert shot["_meta"]["capture_png"]==img["data"]
    print("SCREENSHOT_UI_RESOURCE_AND_PNG_PASS")
    state,err=call("proxy_status");assert not err and state["ok"]
    assert "io.vmosbridge.host" in state["protected"]
    assert not any(k in state for k in ("password","user","host","port","api_key"))
    apps,err=call("proxy_list_apps");assert not err and apps["ok"]
    assert any(x["package"]=="io.vmosbridge.host" and x["protected"] and not x["selected"] for x in apps["apps"])
    rejected,err=call("proxy_set_app",package=PKG,enabled=True)
    assert err and rejected["error"]=="APP_NOT_ELIGIBLE_OR_PROTECTED"
    print("PROXY_IPC_AND_PROTECTED_PACKAGE_PASS")
    if not state["configured"]:
        response,err=call("proxy_set_app",package="com.android.chrome",enabled=True)
        assert err and response["error"]=="CONFIGURE_PROXY_IN_APP_FIRST"
        print("PROXY_UNCONFIGURED_GUARD_PASS")
    # Android shell UID must not be able to call the app's control endpoint.
    unauthorized=subprocess.run([*ADB,"shell","content call --uri content://io.vmosbridge.proxy.control --method status"],capture_output=True,text=True,timeout=20)
    combined=unauthorized.stdout+unauthorized.stderr
    assert not ('"ok":true' in combined or '"configured":' in combined), "Unauthorized caller obtained status"
    if not any(s in combined.lower() for s in ("securityexception","permission denial","mcp host only","error while accessing provider","could not find provider","not allowed","requires")) and unauthorized.returncode==0:
        raise AssertionError("Unauthorized test inconclusive")
    print("PROXY_UNAUTHORIZED_CALLER_REJECTED")
finally:
    if port:adb("forward","--remove","tcp:"+port)
    shell("run-as "+PKG+" rm -f files/extended-test-enabled files/extended-test-endpoint")
