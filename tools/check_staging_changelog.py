"""Verify the preview changelog inside the three packages about to be published."""
import json
from pathlib import Path
import subprocess
import sys
import tarfile
from tempfile import TemporaryDirectory
from zipfile import ZipFile


def check_packages(version, phone, tv, lg):
    generator = Path(__file__).with_name("changelog.mjs")
    expected = json.loads(subprocess.check_output(["node", generator, "--staging", version]))
    for apk in (phone, tv):
        with ZipFile(apk) as package:
            if json.loads(package.read("assets/changelog.json")) != expected:
                raise ValueError(f"Staging changelog mismatch in {apk}")

    with TemporaryDirectory() as scratch:
        subprocess.run(["ar", "x", Path(lg).resolve(), "data.tar.gz"], cwd=scratch, check=True)
        with tarfile.open(Path(scratch) / "data.tar.gz", "r:gz") as package:
            script = package.extractfile("usr/palm/applications/tv.miqat.webos/data.js").read().decode("utf-8")
    data = json.loads(script.removeprefix("var MiqatData = ").rstrip().removesuffix(";"))
    if data["changelog"] != expected["releases"]:
        raise ValueError(f"Staging changelog mismatch in {lg}")


if __name__ == "__main__":
    check_packages(*sys.argv[1:])
