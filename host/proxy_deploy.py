"""Preflight both VMOS packages before writing to the device; never uninstall."""
import json, os, pathlib, re, subprocess, tempfile
ADB=["adb","-s","localhost:54231"]
HOST="io.vmosbridge.host"; PROXY="io.vmosbridge.proxy"
def run(*a,**kw):return subprocess.run([*ADB,*a],timeout=120,**kw)
def adb(*a):return subprocess.check_output([*ADB,*a],timeout=60).decode().strip()
def shell(cmd):return adb("shell",cmd)
def cert(apk):
    sdk=pathlib.Path(os.environ["ANDROID_HOME"])
    signer=next(x/"apksigner" for x in sorted((sdk/"build-tools").iterdir(),reverse=True) if (x/"apksigner").is_file())
    out=subprocess.check_output([str(signer),"verify","--print-certs",str(apk)],text=True)
    digests=tuple(sorted({x.lower() for x in re.findall(r"certificate SHA-256 digest: ([a-fA-F0-9]{64})\s*$", out, re.M)}))
    if not digests: raise RuntimeError("APK signer could not be verified")
    return digests
def provision():
    raw=json.dumps({"tunnel_id":os.environ["OPENAI_TUNNEL_ID"],"api_key":os.environ["CONTROL_PLANE_API_KEY"]}).encode()
    run("shell","-T","run-as "+HOST+" sh -c 'umask 077; mkdir -p files; cat > files/bootstrap.json'",input=raw,check=True,stdout=subprocess.DEVNULL)
def launch():
    adb("shell","run-as "+HOST+" touch files/extended-test-enabled")
    adb("logcat","-c")
    adb("shell","am","start","-W","-n",HOST+"/.MainActivity")

def plan(tmp):
    plans=[]
    for pkg,app in ((PROXY,"proxy"),(HOST,"host")):
        apk=pathlib.Path(app+"/app/build/outputs/apk/debug/app-debug.apk")
        new_signers=cert(apk)
        paths=shell("pm path "+pkg).splitlines()
        if paths:
            if len(paths)!=1 or not paths[0].startswith("package:"):
                raise RuntimeError("Unexpected or split installed APK; no changes made: "+pkg)
            installed=pathlib.Path(tmp)/(app+".apk")
            adb("pull",paths[0][8:],str(installed))
            if new_signers!=cert(installed):
                raise RuntimeError("Signer mismatch; no changes made: "+pkg)
        plans.append((pkg,apk,bool(paths)))
    return plans

def deploy():
    with tempfile.TemporaryDirectory() as tmp:
        plans=plan(tmp)
    for pkg,apk,installed in plans:
        args=["install","-r"] if installed else ["install"]
        adb(*args,str(apk))
        print("Package installed:",pkg)
    if not plans[-1][2]:
        provision()
    launch()
    print("BOTH_APKS_INSTALLED")

if __name__=="__main__":
    deploy()
