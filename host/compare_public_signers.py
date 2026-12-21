"""Offline comparison of public signer fingerprints; never installs or authorizes."""
import argparse
import json
import os
import pathlib
import re
import subprocess
import sys

from proxy_deploy import cert

TARGETS = frozenset(("io.vmosbridge.host", "io.vmosbridge.proxy"))


def signer_set(values):
    if (not isinstance(values, (list, tuple)) or not values
            or any(not isinstance(v, str) or not re.fullmatch("[0-9a-fA-F]{64}", v) for v in values)):
        raise ValueError("Missing or invalid SHA-256 certificate fingerprint")
    normalized = frozenset(v.lower() for v in values)
    if len(normalized) != len(values):
        raise ValueError("Duplicate certificate fingerprint")
    return normalized


def report_records(report):
    entries = report.get("packages") if isinstance(report, dict) else None
    if not isinstance(entries, list) or len(entries) != len(TARGETS):
        raise ValueError("Expected exactly the two VMOS target packages")
    result = {}
    for row in entries:
        if not isinstance(row, dict):
            raise ValueError("Invalid package row")
        name = row.get("package")
        if not isinstance(name, str) or name not in TARGETS or name in result:
            raise ValueError("Duplicate or unexpected package")
        if row.get("state") != "verified_by_android" or type(row.get("version_code")) is not int:
            raise ValueError("Installed package evidence is incomplete")
        result[name] = signer_set(row.get("current_signer_sha256"))
    return result


def apk_identity(path):
    sdk = pathlib.Path(os.environ["ANDROID_HOME"])
    tools = sorted((sdk / "build-tools").glob("*/aapt2"), reverse=True)
    if not tools:
        raise RuntimeError("aapt2 not available")
    info = subprocess.check_output([str(tools[0]), "dump", "badging", str(path)],
                                   text=True, timeout=60)
    match = re.search(r"^package: name='([^']+)'", info, re.MULTILINE)
    if not match:
        raise ValueError("Candidate package ID could not be read")
    return match.group(1), cert(path)


def compare(report, candidate_apks, inspect_candidate=None):
    if inspect_candidate is None:
        inspect_candidate = apk_identity
    installed = report_records(report)
    if len(candidate_apks) != len(TARGETS):
        raise ValueError("Provide exactly two APK candidates")
    candidates = {}
    for apk in candidate_apks:
        name, fingerprints = inspect_candidate(apk)
        if name not in TARGETS or name in candidates:
            raise ValueError("Duplicate or unexpected candidate APK package")
        candidates[name] = signer_set(fingerprints)
    statuses = {name: ("match" if installed[name] == candidates[name] else "mismatch")
                for name in sorted(TARGETS)}
    return {"packages": statuses, "all_signers_match": all(p == "match" for p in statuses.values()),
            "trust": "comparison_only_input_origin_not_authenticated",
            "production_update_authorized": False}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report", type=pathlib.Path)
    parser.add_argument("apks", type=pathlib.Path, nargs=2)
    args = parser.parse_args()
    try:
        result = compare(json.loads(args.report.read_text(encoding="utf-8")), args.apks)
    except (ValueError, RuntimeError, KeyError, OSError, subprocess.SubprocessError) as exc:
        print(json.dumps({"error": type(exc).__name__, "production_update_authorized": False}),
              file=sys.stderr)
        return 2
    print(json.dumps(result, indent=2))
    return 0 if result["all_signers_match"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
