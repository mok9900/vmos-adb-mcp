"""Policy and session orchestration tests. No real ADB connection."""
import subprocess
import unittest
from pathlib import Path
from unittest.mock import patch
import proxy_deploy as deploy

class SafeDeploymentTest(unittest.TestCase):
    def scenario(self, *, existing_only=False, pair_mismatch=False, missing_host=False, mismatch=False, split=False,
                 failed_write=False, failed_link=False, failed_commit=False,
                 ambiguous_commit=False, unavailable=False):
        events = []
        sequence = iter(("101", "102", "103"))
        def fake_adb(*args):
            events.append(args)
            if args[:3] == ("shell", "pm", "install-create"):
                return "unavailable" if unavailable else f"Success: created install session [{next(sequence)}]"
            if args[:3] == ("shell", "pm", "install-add-session"):
                return "Failure [link]" if failed_link else "Success"
            if args[:3] == ("shell", "pm", "install-commit"):
                if ambiguous_commit:
                    raise subprocess.TimeoutExpired(args, 60)
                return "Failure [0]" if failed_commit else "Success"
            if args[0] in ("install", "uninstall"):
                raise AssertionError("Sequential change is forbidden")
            return ""
        def fake_shell(command):
            package = command.removeprefix("pm path ")
            if package == deploy.HOST and missing_host:
                return ""
            if package == deploy.HOST and split:
                return "package:/data/app/a/base.apk\npackage:/data/app/a/split.apk"
            return f"package:/data/app/{package}/base.apk"
        def fake_cert(path):
            if pair_mismatch and "host/app" in str(path): return ("other",)
            return ("wrong",) if mismatch and Path(path).name == "host.apk" else ("same",)
        def fake_write(session, apk):
            events.append(("stage", session, str(apk)))
            if failed_write and session == "103":
                raise RuntimeError("fixture stage failed")
        with patch.object(deploy, "adb", side_effect=fake_adb), \
             patch.object(deploy, "shell", side_effect=fake_shell), \
             patch.object(deploy, "cert", side_effect=fake_cert), \
             patch.object(deploy, "write_child", side_effect=fake_write), \
             patch.object(deploy, "provision") as provision, \
             patch.object(deploy, "launch") as launch:
            error = None
            try:
                deploy.deploy(existing_only=existing_only)
            except (RuntimeError, subprocess.SubprocessError) as exc:
                error = exc
            return events, error, provision.call_count, launch.call_count

    def test_matching_signers_commit_both_once(self):
        events, error, configs, launches = self.scenario()
        self.assertIsNone(error)
        self.assertIn(("shell", "pm", "install-add-session", "101", "102", "103"), events)
        self.assertEqual(events.count(("shell", "pm", "install-commit", "101")), 1)
        self.assertEqual((configs, launches), (0, 1))
        self.assertFalse(any("install-abandon" in event for event in events))

    def test_mismatch_and_split_fail_before_sessions(self):
        for flags, message in (({"mismatch": True}, "Signer mismatch"), ({"split": True}, "split")):
            with self.subTest(flags=flags):
                events, error, configs, launches = self.scenario(**flags)
                self.assertIn(message, str(error))
                self.assertTrue(all(event[0] == "pull" for event in events))
                self.assertEqual((configs, launches), (0, 0))

    def test_existing_only_checks_both_packages_before_writing(self):
        for flags in ({"missing_host": True}, {"pair_mismatch": True}):
            events, error, configs, launches = self.scenario(existing_only=True, **flags)
            self.assertIsNotNone(error)
            self.assertTrue(all(event[0]=="pull" for event in events))
            self.assertEqual((configs,launches),(0,0))

    def test_provision_only_for_new_host_after_commit(self):
        _, error, configs, launches = self.scenario(missing_host=True)
        self.assertIsNone(error)
        self.assertEqual((configs, launches), (1, 1))

    def test_stage_or_link_error_abandons_and_does_not_commit(self):
        for flags in ({"failed_write": True}, {"failed_link": True}):
            with self.subTest(flags=flags):
                events, error, configs, launches = self.scenario(**flags)
                self.assertIsNotNone(error)
                self.assertFalse(any("install-commit" in event for event in events))
                self.assertEqual({event[-1] for event in events if "install-abandon" in event},
                                 {"101", "102", "103"})
                self.assertEqual((configs, launches), (0, 0))

    def test_rejected_or_ambiguous_commit_is_not_retried(self):
        for flags in ({"failed_commit": True}, {"ambiguous_commit": True}):
            with self.subTest(flags=flags):
                events, error, configs, launches = self.scenario(**flags)
                self.assertIsNotNone(error)
                self.assertEqual(events.count(("shell", "pm", "install-commit", "101")), 1)
                self.assertEqual((configs, launches), (0, 0))

    def test_unsupported_session_has_no_sequential_fallback(self):
        events, error, configs, launches = self.scenario(unavailable=True)
        self.assertIsNotNone(error)
        self.assertEqual(events[-1], ("shell", "pm", "install-create", "-r", "--multi-package"))
        self.assertEqual((configs, launches), (0, 0))

class ApkSignerOutputTest(unittest.TestCase):
    def test_legacy_and_current_labels_agree(self):
        digest = "A" * 64
        raw = (f"Signer #1 certificate SHA-256 digest: {digest}\n"
               f"V2 Signer: certificate SHA-256 digest: {digest}\n")
        self.assertEqual(deploy.certificate_fingerprints(raw), (digest.lower(),))

    def test_source_stamp_and_public_key_are_not_apk_signers(self):
        raw = (f"V2 Signer: certificate SHA-256 digest: {'a' * 64}\n"
               f"Source Stamp Signer certificate SHA-256 digest: {'b' * 64}\n"
               f"V2 Signer: public key SHA-256 digest: {'c' * 64}\n")
        self.assertEqual(deploy.certificate_fingerprints(raw), ("a" * 64,))

    def test_stamp_only_fails_closed(self):
        with self.assertRaisesRegex(RuntimeError, "could not be verified"):
            deploy.certificate_fingerprints(f"Source Stamp Signer certificate SHA-256 digest: {'a' * 64}")

    def test_disagreeing_signature_schemes_fail_closed(self):
        raw = (f"V2 Signer: certificate SHA-256 digest: {'a' * 64}\n"
               f"V3.1 Signer: certificate SHA-256 digest: {'b' * 64}\n")
        with self.assertRaisesRegex(RuntimeError, "different signers"):
            deploy.certificate_fingerprints(raw)

if __name__ == "__main__":
    unittest.main()
