import json
import pathlib
import tempfile
import unittest
from evaluate_inspector_evidence import evaluate

class EvidenceGateTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = pathlib.Path(temp.name)
        self.head = "a" * 40
        self.write("fixture-host-signer.txt", "1" * 64)
        self.write("fixture-proxy-signer.txt", "2" * 64)
        self.write("rejected-update.txt", "INSTALL_FAILED_UPDATE_INCOMPATIBLE")
        for filename in ("after-same-signer.txt", "after-rejected-signer.txt"):
            self.write(filename, "preserve_me")
        self.result = {"source_build": self.head, "packages": [
            {"package": "io.vmosbridge.host", "state": "verified_by_android",
             "current_signer_sha256": ["1" * 64], "version_code": 2},
            {"package": "io.vmosbridge.proxy", "state": "verified_by_android",
             "current_signer_sha256": ["2" * 64], "version_code": 1}
        ]}
        self.save()

    def write(self, name, text):
        (self.root / name).write_text(text, encoding="utf-8")

    def save(self):
        self.write("inspector-result.json", json.dumps(self.result))

    def test_positive_cannot_authorize_production(self):
        result = evaluate(self.root, self.head)
        self.assertTrue(result["verified"])
        self.assertFalse(result["production_update_authorized"])

    def test_stale_revision(self):
        with self.assertRaisesRegex(ValueError, "different build"):
            evaluate(self.root, "f" * 40)

    def test_reinstall_is_not_upgrade(self):
        self.result["packages"][0]["version_code"] = 1
        self.save()
        with self.assertRaisesRegex(ValueError, "version 1 to version 2"):
            evaluate(self.root, self.head)

    def test_lost_fixture_data(self):
        self.write("after-rejected-signer.txt", "missing")
        with self.assertRaisesRegex(ValueError, "data retention"):
            evaluate(self.root, self.head)

    def test_same_fixture_signer_for_both_apps(self):
        self.write("fixture-proxy-signer.txt", "1" * 64)
        with self.assertRaisesRegex(ValueError, "distinct"):
            evaluate(self.root, self.head)
