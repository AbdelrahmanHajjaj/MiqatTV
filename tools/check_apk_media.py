"""Check that the APK contains exactly the reviewed shared recordings."""
import argparse
from pathlib import Path
import re
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def phone_announcement_paths(apk, build_tools, announcements):
    aapt2 = build_tools / ("aapt2.exe" if (build_tools / "aapt2.exe").exists() else "aapt2")
    report = subprocess.check_output([str(aapt2), "dump", "resources", str(apk)], encoding="utf-8")
    if re.findall(r"^Package name=(\S+)", report, re.M) != ["tv.miqat.companion"]:
        raise ValueError("APK resource package is not tv.miqat.companion")

    paths = {}
    entries = re.findall(r"^    resource 0x[0-9a-f]+ raw/(\w+)(?: .*)?\n((?:^      .*\n)*)", report, re.M)
    for name, values in entries:
        if name not in announcements:
            continue
        value = re.fullmatch(r"      \(\) \(file\) (res/\S+\.mp3)\n", values)
        if not value or name in paths:
            raise ValueError("APK spoken notice must have one default file: raw/" + name)
        paths[name] = value[1]

    if paths.keys() != announcements.keys() or len(set(paths.values())) != len(paths):
        raise ValueError("APK must bind every approved spoken notice to its own file")
    return {paths[name]: source for name, source in announcements.items()}


def check_apk(apk, media=ROOT / "shared/media", *, phone_build_tools=None):
    sources = list(media.glob("*/*.mp3"))
    if not sources:
        raise ValueError("The canonical media set is missing")
    expected = {}
    announcements = {}
    for source in sources:
        category, name = source.relative_to(media).parts
        if phone_build_tools is not None and category == "announce":
            announcements[source.stem] = source
        else:
            expected[f"assets/{category}/{name}"] = source
    if phone_build_tools is not None:
        expected.update(phone_announcement_paths(apk, phone_build_tools, announcements))
    with zipfile.ZipFile(apk) as package:
        names = [name for name in package.namelist() if name.endswith(".mp3")]
        if len(names) != len(expected) or set(names) != set(expected):
            raise ValueError("APK recordings differ from the complete canonical set")
        for name, source in expected.items():
            if package.getinfo(name).compress_type != zipfile.ZIP_STORED:
                raise ValueError("APK recording cannot be opened as a file descriptor: " + name)
            if package.read(name) != source.read_bytes():
                raise ValueError("APK recording bytes changed: " + name)
    return len(expected)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--phone", type=Path, metavar="BUILD_TOOLS",
                        help="Verify Miqat Phone raw resources with AAPT2 from this SDK build-tools directory")
    args = parser.parse_args()
    print("Verified", check_apk(args.apk, phone_build_tools=args.phone), "exact shared recordings in the APK.")
