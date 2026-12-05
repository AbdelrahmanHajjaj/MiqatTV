"""Check that the APK contains exactly the reviewed shared recordings."""
from collections import Counter
from pathlib import Path
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def check_apk(apk, media=ROOT / "shared/media"):
    expected = {"assets/" + file.relative_to(media).as_posix(): file
                for file in media.glob("*/*.mp3")}
    if not expected:
        raise ValueError("The canonical media set is missing")
    total = len(expected)
    with zipfile.ZipFile(apk) as package:
        names = [name for name in package.namelist() if name.endswith(".mp3")]
        resources = [name for name in names if name.startswith("res/")]
        if resources:
            announcement_paths = [name for name in expected if name.startswith("assets/announce/")]
            announcements = [expected.pop(name) for name in announcement_paths]
            raw = {"res/raw/" + source.name: source for source in announcements}
            if all(name.startswith("res/raw/") for name in resources):
                expected.update(raw)
            else:
                # AAPT2 shortens release resource paths and keeps the entry names in the resource table.
                if Counter(package.read(name) for name in resources) != Counter(source.read_bytes() for source in announcements):
                    raise ValueError("APK spoken notice recordings differ from the approved set")
                names = [name for name in names if not name.startswith("res/")]
        if len(names) != len(expected) or set(names) != set(expected):
            raise ValueError("APK recordings differ from the complete canonical set")
        for name, source in expected.items():
            if package.read(name) != source.read_bytes():
                raise ValueError("APK recording bytes changed: " + name)
    return total


if __name__ == "__main__":
    print("Verified", check_apk(Path(sys.argv[1])), "exact shared recordings in the APK.")
