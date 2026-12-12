#!/usr/bin/env python3
"""Mirror signed public Release assets. The app reads latest.json last."""
import hashlib
import json
import os
from pathlib import Path
import re
import tempfile
from urllib.request import urlopen

RELEASES = "https://github.com/NielaoGanBu/course-schedule/releases"
DOWNLOADS = Path("/opt/course-schedule/app/web/download")


def read_asset(path, limit):
    with urlopen(f"{RELEASES}/{path}", timeout=30) as response:
        if response.status != 200 or not response.url.startswith("https://"):
            raise ValueError("Expected an HTTPS release asset")
        data = response.read(limit + 1)
        if len(data) > limit:
            raise ValueError("Asset exceeds expected size")
        return data


def write_atomic(target, data):
    with tempfile.NamedTemporaryFile(dir=target.parent, delete=False) as tmp:
        name = Path(tmp.name)
        try:
            tmp.write(data)
            tmp.flush()
            os.fchmod(tmp.fileno(), 0o644)
            os.fsync(tmp.fileno())
            tmp.close()
            os.replace(name, target)
        finally:
            name.unlink(missing_ok=True)


def sync(directory, fetch=read_asset):
    directory = directory.resolve(strict=True)
    latest = directory / "latest.json"
    raw = fetch("latest/download/latest.json", 4095)
    meta = json.loads(raw)
    version, code = meta["versionName"], meta["versionCode"]
    size, digest = meta["size"], meta["sha256"]
    if not (re.fullmatch(r"[0-9]+(?:\.[0-9]+){1,3}", version)
            and type(code) is int and 0 < code <= 2147483647
            and type(size) is int and 0 < size <= 100 * 1024 * 1024
            and re.fullmatch(r"[0-9a-f]{64}", digest)):
        raise ValueError("Invalid release metadata")
    current = json.loads(latest.read_bytes()) if latest.exists() else None
    if current and current["versionCode"] >= code and current != meta:
        raise ValueError("Refusing rollback or replacement of an existing version")
    apk = directory / f"usst-kb-{version}.apk"
    if not (apk.is_file() and apk.stat().st_size == size
            and hashlib.sha256(apk.read_bytes()).hexdigest() == digest):
        data = fetch(f"download/v{version}/{apk.name}", size)
        if len(data) != size or hashlib.sha256(data).hexdigest() != digest:
            raise ValueError("APK integrity check failed")
        write_atomic(apk, data)
    if current != meta:
        write_atomic(latest, raw)
        print(f"Published v{version} ({code})")


if __name__ == "__main__":
    sync(DOWNLOADS)
