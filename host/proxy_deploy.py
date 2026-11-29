"""Only replace empty development proxy or host with no staged files; preserve installed APK for rollback."""
import json, os, pathlib, re, subprocess, tempfile
ADB=["adb","-s","localhost:54231"]
HOST="io.vmosbridge.host"; PROXY="io.vmosbridge.proxy"
def run(*a,**kw):return subprocess.run([*ADB,*a],timeout=120,**kw)
def adb(*a):return subprocess.check_output([*ADB,*a],timeout=60).decode().strip()
def shell(cmd):return adb("shell",cmd)
def test(cmd):return run("shell",cmd,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode==0
def cert(apk):
    sdk=pathlib.Path(os.environ["ANDROID_HOME"])
    signer=next(x/"apksigner" for x in sorted((sdk/"build-tools").iterdir(),reverse=True) if (x/"apksigner").is_file())
    out=subprocess.check_output([str(signer),"verify","--print-certs",str(apk)],text=True)
    return tuple(sorted(re.findall(r"certificate SHA-256 digest: ([a-fA-F0-9]+)",out)))
def provision():
    raw=json.dumps({"tunnel_id":os.environ["OPENAI_TUNNEL_ID"],"api_key":os.environ["CONTROL_PLANE_API_KEY"]}).encode()
    run("shell","-T","run-as "+HOST+" sh -c 'umask 077; mkdir -p files; cat > files/bootstrap.json'",input=raw,check=True,stdout=subprocess.DEVNULL)
def launch():
    adb("shell","run-as "+HOST+" touch files/extended-test-enabled")
    adb("logcat","-c")
    adb("shell","am","start","-W","-n",HOST+"/.MainActivity")
with tempfile.TemporaryDirectory() as tmp:
    plans=[]
    for pkg,app in ((PROXY,"proxy"),(HOST,"host")):
        apk=pathlib.Path(app+"/app/build/outputs/apk/debug/app-debug.apk")
        paths=shell("pm path "+pkg).splitlines()
        old=None;replace=False
        if paths and paths[0].startswith("package:"):
            if len(paths)!=1:raise SystemExit("Split APK replacement not supported; existing app preserved")
            old=pathlib.Path(tmp)/(app+".apk");adb("pull",paths[0][8:],str(old))
            replace=cert(apk)!=cert(old)
            if replace:
                # A run-as failure is not evidence of an empty app.
                if not test("run-as "+pkg+" id"):raise SystemExit("Cannot inspect app data safely; existing apps preserved")
                if pkg==PROXY and test("run-as "+pkg+" test -e shared_prefs/secure.xml"):
                    raise SystemExit("Proxy has saved settings and signature differs; existing apps preserved")
                if pkg==HOST:
                    if not test("run-as "+pkg+" sh -c 'test ! -d files/transfers || test -z \"$(ls -A files/transfers)\"'"):
                        raise SystemExit("Host has staged files or cannot inspect them; existing apps preserved")
                    if "io.vmosbridge.host" in shell("settings get secure default_input_method"):
                        raise SystemExit("Host IME is active; existing apps preserved")
        plans.append((pkg,apk,old,replace))
    changed=[]
    try:
        for pkg,apk,old,replace in plans:
            if replace:
                # Only a development install with no proxy profile/staged files; host credentials restored from existing secrets.
                print("Replacing empty development package:",pkg)
                adb("uninstall",pkg);changed.append((pkg,old,replace))
                adb("install",str(apk))
            else:
                adb("install","-r",str(apk));changed.append((pkg,old,replace))
        host=plans[-1]
        if host[2] is None or host[3]:provision()
        # For same-signature upgrades retain existing encrypted config.
        if not test("run-as "+HOST+" test -e files/config.enc") and not test("run-as "+HOST+" test -e files/bootstrap.json"):provision()
        launch()
    except Exception:
        for pkg,old,replace in reversed(changed):
            if old is not None and replace:
                try:
                    run("uninstall",pkg,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
                    adb("install",str(old))
                    if pkg==HOST:provision();adb("shell","am","start","-W","-n",HOST+"/.MainActivity")
                except Exception:print("Rollback needs attention:",pkg)
        raise
print("BOTH_APKS_INSTALLED")
