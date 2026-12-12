import hashlib
import json
from pathlib import Path
from runpy import run_path
import tempfile
import unittest

sync = run_path(str(Path(__file__).with_name("sync-release.py")))["sync"]


class ReleaseSyncTest(unittest.TestCase):
    def test_publish_repair_and_refuse_rollback(self):
        with tempfile.TemporaryDirectory() as root:
            directory = Path(root)
            apk = directory / "usst-kb-2.2.apk"
            latest = directory / "latest.json"
            latest.write_text('{"versionCode":12}')
            meta = dict(versionName="2.2", versionCode=13, size=3,
                        sha256=hashlib.sha256(b"apk").hexdigest())

            def fetch(path, limit):
                if path.endswith("latest.json"):
                    return json.dumps(meta).encode()
                self.assertEqual(path, "download/v2.2/usst-kb-2.2.apk")
                return payload

            payload = b"bad"
            with self.assertRaises(ValueError):
                sync(directory, fetch)
            self.assertFalse(apk.exists())
            self.assertEqual(json.loads(latest.read_text())["versionCode"], 12)
            payload = b"apk"
            sync(directory, fetch)
            apk.write_bytes(b"bad")
            sync(directory, fetch)
            self.assertEqual(apk.read_bytes(), payload)
            payload = b"unexpected"
            sync(directory, fetch)
            for code in [13, 12]:
                meta.update(versionCode=code, sha256="0" * 64)
                with self.assertRaises(ValueError):
                    sync(directory, fetch)
            self.assertEqual(json.loads(latest.read_text())["versionCode"], 13)
