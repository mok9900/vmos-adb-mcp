"""Preflight both VMOS packages before writing to the device; never uninstall."""
import json, os, pathlib, re, subprocess, tempfile
from contextlib import suppress
ADB=["adb","-s","localhost:54231"]
HOST="io.vmosbridge.host"; PROXY="io.vmosbridge.proxy"
def run(*a,**kw):return subprocess.run([*ADB,*a],timeout=120,**kw)
def adb(*a):return subprocess.check_output([*ADB,*a],timeout=60).decode().strip()
def shell(cmd):return adb("shell",cmd)
_APK_SIGNER = re.compile(
    r"^(?:(V[1-4](?:\.[0-9]+)?)\s+)?Signer(?:\s+#[0-9]+)?:?\s+"
    r"certificate SHA-256 digest:\s*([a-f0-9]{64})\s*$", re.IGNORECASE
)

def certificate_fingerprints(output):
    """Read APK signers only; a source stamp is not an Android package signer."""
    by_scheme = {}
    for line in output.splitlines():
        match = _APK_SIGNER.fullmatch(line.strip())
        if match:
            scheme, digest = match.groups()
            by_scheme.setdefault((scheme or "legacy").lower(), set()).add(digest.lower())
    active_sets = {frozenset(values) for values in by_scheme.values()}
    if not active_sets:
        raise RuntimeError("APK signer could not be verified")
    if len(active_sets) != 1:
        raise RuntimeError("APK signature schemes report different signers; compatibility not established")
    return tuple(sorted(next(iter(active_sets))))

def cert(apk):
    sdk=pathlib.Path(os.environ["ANDROID_HOME"])
    signer=next(x/"apksigner" for x in sorted((sdk/"build-tools").iterdir(),reverse=True) if (x/"apksigner").is_file())
    out=subprocess.check_output([str(signer),"verify","--print-certs",str(apk)],text=True,timeout=60)
    return certificate_fingerprints(out)
def provision():
    raw=json.dumps({"tunnel_id":os.environ["OPENAI_TUNNEL_ID"],"api_key":os.environ["CONTROL_PLANE_API_KEY"]}).encode()
    run("shell","-T","run-as "+HOST+" sh -c 'umask 077; mkdir -p files; cat > files/bootstrap.json'",input=raw,check=True,stdout=subprocess.DEVNULL)
def launch():
    adb("shell","am","start","-W","-n",HOST+"/.MainActivity")

def plan(tmp, existing_only=False):
    candidate_signers = None
    plans=[]
    for pkg,app in ((PROXY,"proxy"),(HOST,"host")):
        apk=pathlib.Path(app+"/app/build/outputs/apk/debug/app-debug.apk")
        new_signers=cert(apk)
        if candidate_signers is not None and candidate_signers != new_signers:
            raise RuntimeError("Candidate pair has different signers; control IPC would be denied")
        candidate_signers = new_signers
        paths=shell("pm path "+pkg).splitlines()
        if existing_only and not paths:
            raise RuntimeError("Missing installed package; no changes made")
        if paths:
            if len(paths)!=1 or not paths[0].startswith("package:"):
                raise RuntimeError("Unexpected or split installed APK; no changes made: "+pkg)
            installed=pathlib.Path(tmp)/(app+".apk")
            adb("pull",paths[0][8:],str(installed))
            if new_signers!=cert(installed):
                raise RuntimeError("Signer mismatch; no changes made: "+pkg)
        plans.append((pkg,apk,bool(paths)))
    return plans

def create_session(*extra):
    response = adb("shell", "pm", "install-create", "-r", *extra)
    match = re.fullmatch(r"Success: created install session \[([1-9][0-9]*)\]", response)
    if not match:
        raise RuntimeError("Android did not return a valid install session ID")
    return match.group(1)

def write_child(session, apk):
    size = apk.stat().st_size
    if size <= 0:
        raise RuntimeError("Empty APK; install not committed")
    with apk.open("rb") as source:
        response = run("shell", "-T", "pm", "install-write", "-S", str(size),
                       session, "base.apk", "-", stdin=source, stdout=subprocess.PIPE,
                       stderr=subprocess.STDOUT, text=False, check=True)
    if response.stdout.decode().strip() != f"Success: streamed {size} bytes":
        raise RuntimeError("Android did not confirm the staged APK byte count")

def install_pair(plans):
    sessions = []
    def create(*extra):
        session = create_session(*extra)
        if session in sessions:
            raise RuntimeError("Android unexpectedly reused an install session ID")
        sessions.append(session)
        return session

    committed = False
    try:
        parent = create("--multi-package")
        for _, apk, _ in plans:
            write_child(create(), apk)
        if adb("shell", "pm", "install-add-session", parent, *sessions[1:]) != "Success":
            raise RuntimeError("Android did not attach both APK sessions; no commit attempted")
        # Commit exactly once. A lost response is ambiguous; do not retry or
        # fall back to sequential installation.
        if adb("shell", "pm", "install-commit", parent) != "Success":
            raise RuntimeError("Atomic install not confirmed; stop and verify both packages")
        committed = True
    finally:
        if not committed:
            for session in sessions:
                with suppress(RuntimeError, OSError, subprocess.SubprocessError):
                    adb("shell", "pm", "install-abandon", session)

def deploy(existing_only=False):
    with tempfile.TemporaryDirectory() as tmp:
        plans = plan(tmp, existing_only)
    install_pair(plans)
    if not plans[-1][2]:
        provision()
    launch()
    print("BOTH_APKS_INSTALLED")

if __name__=="__main__":
    import argparse
    cli = argparse.ArgumentParser()
    mode=cli.add_mutually_exclusive_group(required=True)
    mode.add_argument("--existing-only", action="store_true")
    mode.add_argument("--provision-new", action="store_true")
    deploy(existing_only=cli.parse_args().existing_only)
