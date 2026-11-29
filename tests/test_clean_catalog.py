"""Cleanup catalog regressions using small upstream-style source lists."""
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

GENERATOR = Path(__file__).resolve().parents[1] / "tools" / "gen-clean-catalog.py"


class CleanCatalogTest(unittest.TestCase):
    def test_alternates_count_once_and_keep_evidence_prevents_preselection(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            examples = {
                "one/debloat.txt": """
# Ads
com.example.choice # ads service
com.example.support # ads service
com.example.unexplained
com.example.promotions # ads service
com.android.printspooler
com.mediatek.tv.service # ads service
""",
                "one/debloat-alt.txt": """
# Apps
# com.example.choice # needed on this variant
# Keep com.example.support.
com.example.variant
# Ads
com.example.promotions # ads service
""",
                "two/debloat.txt": """
# Ads
com.example.unexplained
com.example.promotions # ads service
# Apps
com.example.support # used by the owner
""",
            }
            for name, source in examples.items():
                file = root / "examples" / name
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text(source, encoding="utf-8")
            result = subprocess.check_output([sys.executable, "-X", "utf8", "-S", "-B", str(GENERATOR), str(root)],
                                             encoding="utf-8")
        header, _, *lines = result.splitlines()
        self.assertIn("3 lists across 2 source groups", header)
        rows = {fields[0]: fields[1:4] for fields in (line.split("\t") for line in lines if not line.startswith("#"))}
        guides = [line.split("\t") for line in lines if line.startswith("# guide\t")]
        self.assertEqual(len(guides), 1)
        self.assertEqual(guides[0][1], "com.android.printspooler")
        self.assertIn("printing", guides[0][2])
        self.assertIn("الطباعة", guides[0][3])
        self.assertEqual(rows, {
            "com.android.printspooler": ["1", "0", "background"],
            "com.example.choice": ["1", "1", "ads"],
            "com.example.support": ["2", "1", "apps"],
            "com.example.unexplained": ["2", "0", "background"],
            "com.example.promotions": ["2", "0", "ads"],
            "com.example.variant": ["1", "0", "apps"],
        })
