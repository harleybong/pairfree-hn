import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
NS = {
    "f": "http://schemas.microsoft.com/appx/manifest/foundation/windows10",
    "uap": "http://schemas.microsoft.com/appx/manifest/uap/windows10",
    "uap10": "http://schemas.microsoft.com/appx/manifest/uap/windows10/10",
    "rescap": "http://schemas.microsoft.com/appx/manifest/foundation/windows10/restrictedcapabilities",
    "desktop": "http://schemas.microsoft.com/appx/manifest/desktop/windows10",
}


def q(prefix, name):
    return f"{{{NS[prefix]}}}{name}"


class StoreManifestTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.root = ET.parse(ROOT / "desktop/store/AppxManifest.xml").getroot()

    def test_capabilities_schema_order(self):
        caps = self.root.find("f:Capabilities", NS)
        self.assertEqual(
            [(child.tag, child.get("Name")) for child in caps],
            [
                (q("f", "Capability"), "internetClient"),
                (q("rescap", "Capability"), "runFullTrust"),
                (q("f", "DeviceCapability"), "bluetooth"),
            ],
        )

    def test_packaged_classic_app_identity_and_floor(self):
        identity = self.root.find("f:Identity", NS)
        self.assertEqual(identity.get("Name"), "HarleyBong.Sonin")
        self.assertEqual(
            identity.get("Publisher"),
            "CN=F5A3D2FC-5764-4FCB-A507-BCA4C1215B5A",
        )
        family = self.root.find("f:Dependencies/f:TargetDeviceFamily", NS)
        self.assertEqual(family.get("Name"), "Windows.Desktop")
        self.assertEqual(family.get("MinVersion"), "10.0.19041.0")
        app = self.root.find("f:Applications/f:Application", NS)
        self.assertEqual(app.get(q("uap10", "RuntimeBehavior")), "packagedClassicApp")
        self.assertEqual(app.get(q("uap10", "TrustLevel")), "mediumIL")
        self.assertIn("uap10", self.root.get("IgnorableNamespaces").split())

    def test_version_rewrite_touches_identity_only(self):
        # Regression: the pack script once rewrote every Version="x.y.z.w",
        # which also matched inside MinVersion="10.0.19041.0" and shipped a
        # package whose Windows floor was the app version (3.0.3.0).
        script = (ROOT / "desktop/store/build-msix.ps1").read_text(encoding="utf-8")
        self.assertNotIn("-replace 'Version=", script)
        pattern = re.search(r"\[regex\]::new\('([^']+)'\)", script)
        self.assertIsNotNone(pattern)
        self.assertIn("<Identity", pattern.group(1))
        self.assertIn(".Replace($manifest,", script)
        self.assertIn(", 1)", script)

        manifest = (ROOT / "desktop/store/AppxManifest.xml").read_text(encoding="utf-8")
        rewritten, count = re.subn(
            pattern.group(1), r"\g<1>9.8.7.0\g<2>", manifest, count=1
        )
        self.assertEqual(count, 1)
        root = ET.fromstring(rewritten)
        self.assertEqual(root.find("f:Identity", NS).get("Version"), "9.8.7.0")
        family = root.find("f:Dependencies/f:TargetDeviceFamily", NS)
        self.assertEqual(family.get("MinVersion"), "10.0.19041.0")
        self.assertEqual(family.get("MaxVersionTested"), "10.0.26100.0")


if __name__ == "__main__":
    unittest.main()
