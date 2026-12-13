"""The Edifier data (data/edifier/) must hold together, and its vectors must re-frame."""
import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "data" / "edifier"


def load(name):
    return json.loads((DATA / name).read_text(encoding="utf-8"))


def v1(cmd, payload=b""):
    body = bytes([0xAA, 1 + len(payload), cmd]) + payload
    chk = (0x2019 + sum(body)) & 0xFFFF
    return body + bytes([chk >> 8, chk & 0xFF])


def v1_reply(cmd, payload=b""):
    body = bytes([0xBB, 1 + len(payload), cmd]) + payload
    chk = (0x2019 + sum(body)) & 0xFFFF
    return body + bytes([chk >> 8, chk & 0xFF])


def v2(cmd, payload=b"", reply=False, xor=False):
    w = bytes(b ^ 0xA5 for b in payload) if xor else payload
    body = bytes([0xBB if reply else 0xAA, 0xEC, cmd, len(w) >> 8, len(w) & 0xFF]) + w
    return body + bytes([sum(body) & 0xFF])


class EdifierVectors(unittest.TestCase):
    def test_vectors_reframe(self):
        """Every vector must be exactly the frame its input describes (v1 checksum / v2 sum)."""
        for v in load("vectors.json")["vectors"]:
            b = bytes.fromhex(v["bytes"])
            name = v["name"]
            if name.startswith("v1 "):
                if "reply" in name:
                    cmd = b[2]
                    payload = b[3:-2]
                    self.assertEqual(v1_reply(cmd, payload), b, name)
                else:
                    cmd = b[2]
                    payload = b[3:-2]
                    self.assertEqual(v1(cmd, payload), b, name)
            else:
                cmd = b[2]
                length = (b[3] << 8) | b[4]
                payload = b[5:5 + length]
                xor = "XOR" in name
                if xor:
                    payload = bytes(p ^ 0xA5 for p in payload)
                self.assertEqual(v2(cmd, payload, reply=b[0] == 0xBB, xor=xor), b, name)

    def test_vectors_parse(self):
        """Each vector's length fields must agree with its actual length."""
        for v in load("vectors.json")["vectors"]:
            b = bytes.fromhex(v["bytes"])
            head = b[0]
            self.assertIn(head, (0xAA, 0xBB), v["name"])
            if len(b) > 1 and b[1] == 0xEC:
                length = (b[3] << 8) | b[4]
                self.assertEqual(6 + length, len(b), v["name"])
            else:
                self.assertEqual(b[1], 1 + len(b) - 5, v["name"])


class EdifierCommands(unittest.TestCase):
    def test_commands_hold_together(self):
        table = load("commands.json")
        ids = [c["id"] for c in table["commands"]]
        self.assertEqual(len(ids), len(set(ids)), "one entry per command id")
        gets = [c["command"] for c in table["commands"]]
        sets = [c["set"] for c in table["commands"] if "set" in c]
        self.assertEqual(len(gets), len(set(gets)), "get numbers are unique")
        self.assertEqual(len(sets), len(set(sets)), "set numbers are unique")
        self.assertFalse(set(gets) & set(sets), "no number is both a get and a set")
        self.assertTrue({"07", "C2", "CD", "CE", "CF"} <= set(table.get("never", {})),
                        "the never-send commands include 07 reset, C2 playback, CD disconnect, CE power off, CF re-pair")
        never_numbers = {int(k, 16) for k in table.get("never", {})}
        for c in table["commands"]:
            self.assertNotIn(c["command"], never_numbers, c["id"])
            if "set" in c:
                self.assertNotIn(c["set"], never_numbers, c["id"])
        self.assertEqual({"legacy": 0}, table["features"])
        for c in table["commands"]:
            self.assertEqual("legacy", c["feature"], c["id"])
        research = load("research/commands.json")
        rids = {c["id"] for c in research["commands"]}
        self.assertTrue(set(ids) <= rids, "every curated command is in the research table")
        self.assertIn("a2dp_query", rids - set(ids), "the unbuilt a2dp_query stays in research only")

    def test_models(self):
        table = load("commands.json")
        models = table["models"]
        self.assertEqual(269, len(models), "the whole Edifier Connect product table")
        self.assertEqual(269, len({m["app_id"] for m in models}), "one entry per app product id")
        searches = [m["search_uuid"] for m in models if m["search_uuid"]]
        self.assertEqual(len(searches), len(set(searches)), "search UUIDs are unique")
        self.assertEqual(3, sum(1 for m in models if not m["service"]), "three USB-C products have no Bluetooth link")
        self.assertEqual(266, sum(1 for m in models if m["transport"] != ["usb"]), "266 Bluetooth products")
        self.assertEqual(265, sum(1 for m in models if m["transport"] != ["usb"] and not m.get("tested")),
                         "265 Bluetooth models await a hardware test")
        for m in models:
            if m["transport"] == ["usb"]:
                self.assertIn("catalogued only", m["evidence"], m["name"])
        ids = [c["id"] for c in table["commands"]]
        self.assertIn("phone_audio_decoding_query", ids, "decimal 104 is the phone audio decoding query")
        self.assertNotIn("custom_eq", ids, "the real custom EQ (43 to 47) is not sent yet")
        tested = [m["name"] for m in models if m.get("tested")]
        self.assertEqual(["W820NB Plus"], tested, "only the Plus has been tried on hardware")
        for m in models:
            if m["service"]:
                self.assertTrue(re.fullmatch(r"4809[0-9a-f]{4}-1a48-11e9-ab14-d663bd873d93", m["service"]), m["name"])
            self.assertTrue(m["bluetooth_names"], m["name"])
            self.assertIn(m["kind"], ("earbuds", "headphones", "speaker", "usb"), m["name"])
        plus = next(m for m in models if m["name"] == "W820NB Plus")
        self.assertEqual("4809a501-1a48-11e9-ab14-d663bd873d93", plus["service"])
        self.assertEqual("0000a500-0000-1000-8000-00805f9b34fb", plus["search_uuid"])

    def test_devices_match_commands(self):
        devices = load("devices.json")["products"]
        table = load("commands.json")
        self.assertEqual(len(table["models"]), len(devices))
        self.assertEqual({m["name"] for m in table["models"]}, {d["name"] for d in devices})
        self.assertEqual({str(m["app_id"]) for m in table["models"]}, {d["id"] for d in devices})
        for d in devices:
            self.assertEqual(d["name"] == "W820NB Plus", d["hardware_test"], d["name"])
            self.assertIn(d["verification"], ("apk", "capture"), d["name"])

    def test_usb_is_catalogued_only_everywhere(self):
        devices = {d["id"]: d for d in load("devices.json")["products"]}
        for app_id in ("174", "537", "183"):
            self.assertIn("Catalogued only", devices[app_id]["controls"], app_id)
        gen = (ROOT / "tools/gen_edifier_table.py").read_text(encoding="utf-8")
        self.assertIn("Catalogued only (USB-C, no Bluetooth control)", gen)
        page = (ROOT / "docs/devices/edifier.md").read_text(encoding="utf-8")
        self.assertEqual(3, page.count("Catalogued only (USB-C, no Bluetooth control)"))
        self.assertIn("265 Bluetooth models await a hardware test", page)

    def test_services_match_kotlin(self):
        """The generated catalogue carries the services; EdifierTalk keeps only the shared constants."""
        talk = (ROOT / "android/protocol/src/main/kotlin/io/github/omegadestroyer/pairfree/protocol/edifier/EdifierTalk.kt").read_text(encoding="utf-8")
        self.assertIn("EDF00000-EDFE-DFED-FEDF-EDFEDFEDFEDF", talk)
        self.assertIn("48090001-1a48-11e9-ab14-d663bd873d93", talk)
        gradle = (ROOT / "android/protocol/tables.gradle.kts").read_text(encoding="utf-8")
        self.assertIn("class GenerateEdifierTables", gradle)


if __name__ == "__main__":
    unittest.main()
