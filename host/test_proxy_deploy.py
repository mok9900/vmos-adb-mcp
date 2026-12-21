"""Test update decisions without connecting to an Android device."""
import unittest
from pathlib import Path
from unittest.mock import patch
import proxy_deploy as deploy

class SafeDeploymentTest(unittest.TestCase):
    def run_case(self, paths, signers):
        records=[]
        def fake_adb(*args):
            records.append(args)
            return ""
        def fake_shell(command):
            return paths[command.removeprefix("pm path ")]
        def fake_cert(path):
            return signers(Path(path))
        with patch.object(deploy,"adb",side_effect=fake_adb), \
             patch.object(deploy,"shell",side_effect=fake_shell), \
             patch.object(deploy,"cert",side_effect=fake_cert), \
             patch.object(deploy,"provision") as provision, \
             patch.object(deploy,"launch") as launch:
            error=None
            try: deploy.deploy()
            except RuntimeError as exc: error=str(exc)
            return records,error,provision.call_count,launch.call_count

    def paths(self, proxy="package:/data/app/proxy/base.apk", host="package:/data/app/host/base.apk"):
        return {deploy.PROXY:proxy,deploy.HOST:host}
    
    def test_same_signer_retains_data_and_configuration(self):
        events,error,configs,launches=self.run_case(self.paths(),lambda path: ("a",))
        self.assertIsNone(error)
        self.assertEqual([event[:2] for event in events if event[0]=="install"],[("install","-r")]*2)
        self.assertEqual((configs,launches),(0,1))
        self.assertFalse(any(event[0]=="uninstall" for event in events))
    
    def test_second_package_mismatch_blocks_both_before_install(self):
        events,error,configs,launches=self.run_case(self.paths(),lambda path: ("b" if path.name=="host.apk" else "a",))
        self.assertIn("Signer mismatch",error)
        self.assertTrue(all(event[0]=="pull" for event in events))
        self.assertEqual((configs,launches),(0,0))
    
    def test_split_package_is_not_touched(self):
        events,error,configs,launches=self.run_case(self.paths(host="package:/a\npackage:/b"),lambda path: ("a",))
        self.assertIn("split",error)
        self.assertTrue(all(event[0]=="pull" for event in events))
        self.assertEqual((configs,launches),(0,0))
    
    def test_provision_only_for_new_host(self):
        events,error,configs,launches=self.run_case(self.paths(host=""),lambda path: ("a",))
        self.assertIsNone(error)
        self.assertEqual((configs,launches),(1,1))
        self.assertEqual([e[1] for e in events if e[0]=="install"][0],"-r")
        self.assertTrue([e for e in events if e[0]=="install"][1][1].endswith(".apk"))

if __name__=="__main__":
    unittest.main()
