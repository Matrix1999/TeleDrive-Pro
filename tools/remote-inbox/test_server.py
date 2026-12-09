import hashlib
import tempfile
import unittest
from pathlib import Path
from server import stage, load_offer, prepare_spool, folder_parts, list_offers

class InboxTest(unittest.TestCase):
    def test_stage_and_restart(self):
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            spool = prepare_spool(base / "spool")
            source = base / "clip.mp4"
            source.write_bytes(b"test" * 100)
            offer = stage(spool, source, "Videos/2026")
            self.assertEqual(offer, load_offer(spool, offer["id"]))
            self.assertEqual(offer["sha256"], hashlib.sha256(source.read_bytes()).hexdigest())
            self.assertIsNone(load_offer(spool, "../clip"))
            self.assertEqual((spool / (offer["id"] + ".data")).read_bytes(), source.read_bytes())

    def test_offer_pagination_and_removed_files(self):
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            spool = prepare_spool(base / "spool")
            source = base / "note.txt"
            source.write_text("hello")
            staged = sorted([stage(spool, source, "") for _ in range(3)], key=lambda o: o["id"])
            self.assertEqual(list_offers(spool, limit=2), staged[:2])
            self.assertEqual(list_offers(spool, staged[1]["id"]), staged[2:])
            (spool / (staged[0]["id"] + ".data")).unlink()
            self.assertEqual(list_offers(spool), staged[1:])
            with self.assertRaises(ValueError):
                list_offers(spool, "../bad")

    def test_bad_folders(self):
        for value in ("../folder", "/root", "foo/../bar", "a//b", "a/"):
            with self.subTest(value=value), self.assertRaises(ValueError):
                folder_parts(value)

if __name__ == "__main__":
    unittest.main()
