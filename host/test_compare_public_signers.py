import unittest
from compare_public_signers import compare

HOST, PROXY = "io.vmosbridge.host", "io.vmosbridge.proxy"

class ComparePublicSignersTest(unittest.TestCase):
    def setUp(self):
        self.report = {"packages": [
            {"package": HOST, "state": "verified_by_android", "version_code": 1,
             "current_signer_sha256": ["a" * 64]},
            {"package": PROXY, "state": "verified_by_android", "version_code": 1,
             "current_signer_sha256": ["b" * 64]},
        ]}
        self.apks = {1: (PROXY, ["B" * 64]), 2: (HOST, ["a" * 64])}

    def compare(self):
        return compare(self.report, [1, 2], self.apks.__getitem__)

    def test_matches_without_authorizing(self):
        r = self.compare()
        self.assertTrue(r["all_signers_match"])
        self.assertFalse(r["production_update_authorized"])

    def test_mismatch_names_the_package(self):
        self.apks[1] = (PROXY, ["d" * 64])
        r = self.compare()
        self.assertEqual(r["packages"], {HOST: "match", PROXY: "mismatch"})
        self.assertFalse(r["all_signers_match"])

    def test_same_file_twice_is_not_valid(self):
        self.apks[2] = self.apks[1]
        with self.assertRaisesRegex(ValueError, "candidate"):
            self.compare()

    def test_missing_signer_is_not_a_match(self):
        self.report["packages"][0]["current_signer_sha256"] = []
        with self.assertRaisesRegex(ValueError, "fingerprint"):
            self.compare()

    def test_duplicates_are_rejected(self):
        self.report["packages"][0]["current_signer_sha256"] = ["a" * 64, "A" * 64]
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            self.compare()

    def test_wrong_status_is_rejected(self):
        self.report["packages"][0]["state"] = "signer_unavailable"
        with self.assertRaisesRegex(ValueError, "incomplete"):
            self.compare()
