"""Local deployment tests. These never connect to a phone."""
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import phone_updates as updates


class PhoneUpdatesTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        root = Path(folder.name)
        apk = root / "app-personal.apk"
        apk.write_bytes(b"test update")
        (root / "output-metadata.json").write_text(json.dumps({
            "applicationId": updates.PACKAGE, "variantName": "personal",
            "elements": [{"outputFile": apk.name, "versionCode": 3, "versionName": "1.2"}]
        }))
        self.enterContext(patch.multiple(updates, ROOT=root, STATE=root / "phone.json", APK=apk))
        self.adb = self.enterContext(patch.object(updates, "adb"))
        self.adb.side_effect = self.command
        self.devices = "usb device model:Motorola transport_id:3"
        self.android_id = "1234abcd"
        self.install_result = "Success"
        self.config = {"project": str(root), "phone": updates.fingerprint(("-t", "3"))}
        updates.stage(self.config)

    def command(self, *args, **kwargs):
        if args == ("devices", "-l"):
            return "List of devices attached\n" + self.devices
        self.assertEqual(args[:2], ("-t", "3"))
        if args[2:] == ("shell", "settings", "get", "secure", "android_id"):
            return self.android_id
        if args[2:] == ("shell", "pm", "path", updates.PACKAGE):
            return "package:/data/app/example/base.apk"
        self.assertEqual(args[2:], ("install", "-r", str(updates.ROOT / "dist/Quick-Notes-1.2.apk")))
        return self.install_result

    def installs(self):
        return sum("install" in call.args for call in self.adb.call_args_list)

    def test_updates_once_and_preserves_data(self):
        updates.install(updates.load())
        updates.install(updates.load())
        self.assertEqual(self.installs(), 1)

    def test_offline_then_reconnect(self):
        self.devices = "usb unauthorized transport_id:1"
        updates.install(updates.load())
        self.assertEqual(self.installs(), 0)
        self.devices = "wireless device model:Motorola transport_id:3"
        updates.install(updates.load())
        self.assertEqual(self.installs(), 1)

    def test_wrong_device_or_multiple(self):
        self.android_id = "feed1234"
        with self.assertRaisesRegex(RuntimeError, "different phone"):
            updates.install(updates.load())
        self.devices += "\nsecond device transport_id:7"
        with self.assertRaisesRegex(RuntimeError, "just one phone"):
            updates.install(updates.load())
        self.assertEqual(self.installs(), 0)

    def test_apk_changed(self):
        (updates.ROOT / "dist/Quick-Notes-1.2.apk").write_bytes(b"other")
        with self.assertRaisesRegex(RuntimeError, "changed"):
            updates.install(updates.load())
        self.assertEqual(self.installs(), 0)

    def test_install_failure_does_not_uninstall_or_mark_as_installed(self):
        self.install_result = "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]"
        with self.assertRaisesRegex(RuntimeError, "INCOMPATIBLE"):
            updates.install(updates.load())
        self.assertNotIn("installed", updates.load())
        self.assertEqual(self.installs(), 1)

    def test_enrollment_requires_consent_and_can_be_revoked(self):
        updates.STATE.unlink()
        with patch("builtins.input", side_effect=["2", "n", "2", "y", "5"]), patch.object(
                updates, "adb", wraps=lambda *args: "Motorola" if args[-1] == "ro.product.model" else self.command(*args)):
            updates.main()
            self.assertFalse(updates.STATE.exists())
            updates.main()
            self.assertEqual(updates.load()["phone"], self.config["phone"])
            updates.main()
            self.assertFalse(updates.STATE.exists())


if __name__ == "__main__":
    unittest.main()
