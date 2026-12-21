"""Check disposable Android proof. This has no device or network access."""
import argparse
import json
import pathlib
import re

PACKAGES = {"io.vmosbridge.host", "io.vmosbridge.proxy"}

def unique(root, name):
    matches = list(root.rglob(name))
    if len(matches) != 1:
        raise ValueError(f"Expected exactly one {name}, found {len(matches)}")
    return matches[0].read_text(encoding="utf-8")

def evaluate(root, head):
    digests = {f"io.vmosbridge.{module}": unique(root, f"fixture-{module}-signer.txt").strip().lower()
               for module in ("host", "proxy")}
    if len(set(digests.values())) != 2 or any(not re.fullmatch(r"[a-f0-9]{64}", x) for x in digests.values()):
        raise ValueError("Expected two distinct fixture fingerprints")
    payload = json.loads(unique(root, "inspector-result.json"))
    if not re.fullmatch(r"[a-f0-9]{40}", head) or payload.get("source_build") != head:
        raise ValueError("Evidence belongs to a different build")
    records = payload["packages"]
    if len(records) != len(PACKAGES) or {p["package"] for p in records} != PACKAGES:
        raise ValueError("Wrong package set")
    if any(p["state"] != "verified_by_android" or p["current_signer_sha256"] != [digests[p["package"]]] for p in records):
        raise ValueError("Android signer mismatch")
    if {p["package"]: p["version_code"] for p in records} != {"io.vmosbridge.host": 2, "io.vmosbridge.proxy": 1}:
        raise ValueError("Fixture host did not advance from version 1 to version 2")
    if "INSTALL_FAILED_UPDATE_INCOMPATIBLE" not in unique(root, "rejected-update.txt"):
        raise ValueError("Missing Android rejection of mismatched signer")
    if any(unique(root, key).strip() != "preserve_me" for key in ("after-same-signer.txt", "after-rejected-signer.txt")):
        raise ValueError("Fixture data retention failed")
    return {"verified": True, "scope": "disposable_android_11_only", "source_build": head,
            "android_signers_verified": sorted(PACKAGES),
            "same_signer_fixture_data_preserved": True, "same_signer_upgrade": "1_to_2",
            "mismatched_update_blocked_fixture_data_preserved": True,
            "production_update_authorized": False}

def main():
    a = argparse.ArgumentParser()
    a.add_argument("--evidence-root", type=pathlib.Path, required=True)
    a.add_argument("--head", required=True)
    a.add_argument("--output", type=pathlib.Path, required=True)
    args = a.parse_args()
    result = evaluate(args.evidence_root, args.head)
    args.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print("DISPOSABLE_ANDROID_EVIDENCE_GATE_PASS")

if __name__ == "__main__":
    main()
