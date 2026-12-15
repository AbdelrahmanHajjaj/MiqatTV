"""Run pure Java guards without an Android runtime or a TV."""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]

def core_runtime():
    core = ROOT / "shared/core/build/libs/core-jvm.jar"
    assert core.is_file(), "Build the launcher/shared core first to compile the JVM rules"
    cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
    stdlib = list((cache / "caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.2.10").glob("*/*.jar"))
    assert len(stdlib) == 1, "Use the shared core's pinned Kotlin runtime"
    return os.pathsep.join(map(str, [core, stdlib[0]]))

def adhan_sources():
    sources = sorted((ROOT / 'platforms/android-tv/build/generated/adhan').rglob('*.java'))
    assert len(sources) == 19, 'Build the launcher first to prepare pinned Adhan sources'
    return [*(str(file) for file in sources),
            str(ROOT / 'platforms/android-tv/src/main/java/com/batoulapps/adhan/data/CalendarUtil.java')]

class JavaChecks(unittest.TestCase):
    def test_android_build_requires_rendered_settings_rows(self):
        cases = [
            ("tv", "platforms/android-tv/src/main/java/tv/miqat/home", "SettingsActivity.java",
             "device.about|device.about|", ',\n                new Row("device.about")', '\n                }', ''),
            ("tv", "platforms/android-tv/src/main/java/tv/miqat/home", "PrayerDayActivity.java",
             "prayer.adhan-isha|prayer.adhan-isha|", 'boolean prayer = PrayerRules.INSTANCE.isPrayer(i)', ';',
             'boolean prayer = PrayerRules.INSTANCE.isPrayer(i) && i != PrayerDay.ISHA;'),
            ("tv", "platforms/android-tv/src/main/java/tv/miqat/home", "SettingsActivity.java",
             "offsets.isha|offsets.isha|", 'for (int i = 0; i < t.prayerNames().length; i++) {', '{',
             'for (int i = 0; i < t.prayerNames().length - 1; i++) {'),
            ("tv", "platforms/android-tv/src/main/java/tv/miqat/home", "SettingsActivity.java",
             "offsets.reset|offsets.reset|", 'result.add(new Row("offsets.reset")', '});', ''),
            ("tv", "platforms/android-tv/src/main/java/tv/miqat/home", "SettingsActivity.java",
             "tests.card|tests.card|", '            testAction("tests.card", ', 'this::showTestCard),\n', ''),
            ("phone", "companion/android/src/main/java/tv/miqat/companion", "PhoneUi.java",
             "device.about|device.about|", 'a.views.navigationRow(support, "book"', '.setTag("phone.section.about");', ''),
            ("phone", "companion/android/src/main/java/tv/miqat/companion", "PhoneUi.java",
             "prayer.method|prayer.method|calculation", 'control(data.controls.get(rows.getString(i)))', ';', ';'),
            ("phone", "companion/android/src/main/java/tv/miqat/companion", "PhoneUi.java",
             "offsets.isha|call.isha.offset|offsets", 'for (int i = 0; i < PhoneStore.PRAYERS.length; i++) {', '{',
             'for (int i = 0; i < PhoneStore.PRAYERS.length - 1; i++) {'),
            ("phone", "companion/android/src/main/java/tv/miqat/companion", "PhoneAppearance.java",
             "appearance.prayers|appearance.prayers|", ', "appearance.prayers"', '"appearance.prayers"', ''),
            ("phone", "companion/android/src/main/java/tv/miqat/companion", "PhoneAppearance.java",
             "appearance.cycle|appearance.cycle|", 'a.phoneUi.control(a.phoneUi.data.controls.get("appearance.cycle"))', ';', ''),
            ("phone", "companion/android/src/main/java/tv/miqat/companion", "PhoneUi.java",
             "prayer.adhan-fajr|prayer.adhan-fajr|adhan-prayers", '() -> open("adhan-prayers")', 'adhan-prayers")',
             '() -> open("unreachable-prayers")'),
            ("phone", "companion/android/src/main/java/tv/miqat/companion", "PhoneRadioUi.java",
             "radio.playback|radio.playback|", 'playback = a.views.toggle(', ';', 'playback = new Switch(a);'),
            ("phone", "companion/android/src/main/java/tv/miqat/companion", "PhoneRadioUi.java",
             "radio.resume|radio.resume|", 'a.views.toggle(body, a.t("phone_radio_resume_after_adhan"),',
             '.setTag(resumeId);', ''),
            ("phone", "companion/android/src/main/java/tv/miqat/companion", "PhoneUi.java",
             "tests.adhan-short|tests.adhan-short|audio", '() -> open("tests")', 'tests")',
             '() -> open("unreachable-tests")'),
            ("phone", "companion/android/src/main/java/tv/miqat/companion", "PhoneUi.java",
             "prayer.online|prayer.online|", 'View compare = a.views.navigationRow(a.body, "clock",', ';',
             'View compare = new View(a);'),
        ]
        with tempfile.TemporaryDirectory() as temp:
            subprocess.run([shutil.which("javac"), "-d", temp, str(ROOT / "tools/AndroidUiRenderers.java")], check=True)
            phone_rows = subprocess.check_output([shutil.which("node"), "--input-type=module", "-e",
                "import {androidPhoneRendererRows} from './companion/generate.mjs'; console.log(androidPhoneRendererRows().join('\\n'))"],
                cwd=ROOT, text=True).splitlines()
            java = [shutil.which("java"), "-cp", temp, "AndroidUiRenderers"]
            result = subprocess.run([*java, "phone", str(ROOT / "companion/android/src/main/java/tv/miqat/companion"),
                *(row for row in phone_rows if not row.startswith("appearance.reset|"))], capture_output=True, text=True)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("Unpresented Android phone binding: appearance.reset", result.stderr)
            for index, (shell, directory, filename, entry, first, last, replacement) in enumerate(cases):
                with self.subTest(shell=shell, entry=entry):
                    source = Path(temp) / str(index)
                    shutil.copytree(ROOT / directory, source)
                    command = [*java, shell, str(source), *(phone_rows if shell == "phone" else [entry])]
                    subprocess.run(command, check=True, capture_output=True)
                    target = source / filename
                    original = target.read_text(encoding="utf-8")
                    self.assertEqual(original.count(first), 1)
                    start = original.index(first)
                    end = original.index(last, start) + len(last)
                    changed = original[:start] + replacement + original[end:]
                    if shell == "phone" and entry.startswith("device.about|"):
                        self.assertIn('if (a.section.equals("about")) return a.t(data.actionLabel(PhoneControls.id("device.about"', changed)
                    target.write_text(changed, encoding="utf-8")
                    result = subprocess.run(command, capture_output=True, text=True, encoding="utf-8")
                    self.assertNotEqual(result.returncode, 0)
                    failure = result.stderr.split("Missing Android " + shell + " renderer: ", 1)
                    self.assertEqual(len(failure), 2, result.stderr)
                    self.assertIn(entry.split("|")[0], failure[1].splitlines()[0].split(", "))

    def test_phone_schedule_uses_explicit_zone_and_shared_adhan_rules(self):
        runtime = core_runtime()
        with tempfile.TemporaryDirectory() as output:
            source = ROOT / 'companion/android/src/main/java/tv/miqat/companion'
            subprocess.run([shutil.which('javac'), '-encoding', 'UTF-8', '-cp', runtime, '-d', output,
                            *adhan_sources(), str(source / 'PrayerMethod.java'), str(source / 'PhoneSchedule.java'),
                            str(ROOT / 'tests/PhoneScheduleCheck.java')], check=True, capture_output=True)
            subprocess.run([shutil.which('java'), '-cp', output + os.pathsep + runtime,
                            'tv.miqat.companion.PhoneScheduleCheck'], check=True, capture_output=True)

    def test_appearance_rotation_policy(self):
        runtime = core_runtime()
        with tempfile.TemporaryDirectory() as output:
            source = ROOT / "platforms/android-tv/src/main/java/tv/miqat/home"
            subprocess.run([shutil.which("javac"), "-encoding", "UTF-8", "-cp", runtime, "-d", output,
                str(source / "AppearanceCycle.java"), str(ROOT / "tests/AppearanceCycleCheck.java")], check=True, capture_output=True)
            subprocess.run([shutil.which("java"), "-cp", output + os.pathsep + runtime, "tv.miqat.home.AppearanceCycleCheck"], check=True, capture_output=True)

    def test_background_resolution_and_memory_budget(self):
        with tempfile.TemporaryDirectory() as output:
            source = ROOT / "platforms/android-tv/src/main/java/tv/miqat/home"
            subprocess.run([shutil.which("javac"), "-encoding", "UTF-8", "-d", output,
                *(str(source / name) for name in ("Tokens.java", "BackgroundSize.java")),
                str(ROOT / "tests/BackgroundSizeCheck.java")], check=True, capture_output=True)
            subprocess.run([shutil.which("java"), "-cp", output, "tv.miqat.home.BackgroundSizeCheck"], check=True, capture_output=True)

    def test_home_layout_modes_and_prayer_selection(self):
        runtime = core_runtime()
        with tempfile.TemporaryDirectory() as output:
            source = ROOT / "platforms/android-tv/src/main/java/tv/miqat/home"
            subprocess.run([shutil.which("javac"), "-encoding", "UTF-8", "-cp", runtime, "-d", output,
                *(str(source / name) for name in ("Tokens.java", "FavouriteChoice.java", "HomeLayout.java")),
                str(ROOT / "tests/HomeLayoutCheck.java")], check=True, capture_output=True)
            subprocess.run([shutil.which("java"), "-cp", output + os.pathsep + runtime, "tv.miqat.home.HomeLayoutCheck"], check=True, capture_output=True)

    def test_prayer_vectors_cover_each_prayer_in_order(self):
        import json
        import re
        import xml.etree.ElementTree as ET
        ns = "{http://schemas.android.com/apk/res/android}"
        names = ["fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha"]
        canonical = json.loads((ROOT / "shared/design/prayer-icons.json").read_text())
        self.assertEqual([icon["id"] for icon in canonical["prayers"]], names)
        source = (ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/PrayerIcon.java").read_text()
        self.assertEqual(re.findall(r"R.drawable.ic_prayer_(\w+)", source), names)
        paths = []
        for i, name in enumerate(names):
            icon = ET.parse(ROOT / f"platforms/android-tv/src/main/res/drawable/ic_prayer_{name}.xml").getroot()
            self.assertEqual((icon.get(ns + "viewportWidth"), icon.get(ns + "viewportHeight")), (str(canonical["size"]),) * 2)
            path = icon.find("path")
            self.assertEqual(path.get(ns + "fillColor"), "#00000000")
            self.assertGreater(float(path.get(ns + "strokeWidth")), 0)
            self.assertEqual(float(path.get(ns + "strokeWidth")), canonical["strokeWidth"])
            self.assertEqual(path.get(ns + "strokeColor"), "#FFFFFFFF")
            self.assertEqual(path.get(ns + "strokeLineCap"), "round")
            self.assertEqual(path.get(ns + "strokeLineJoin"), "round")
            self.assertEqual(path.get(ns + "pathData"), canonical["prayers"][i]["path"])
            paths.append(path.get(ns + "pathData"))
        self.assertTrue(all(paths))
        self.assertEqual(len(set(paths)), 6, "Each prayer needs a distinct glyph")

    def test_background_patterns_and_translations(self):
        import json
        import re
        import xml.etree.ElementTree as ET
        ns = "{http://schemas.android.com/apk/res/android}"
        java = ROOT / "platforms/android-tv/src/main/java/tv/miqat/home"
        modes = re.findall(r'"([^"\n]+)"', re.search(r'BACKGROUNDS = \{([^}]+)', (java / "ThemeCatalog.java").read_text()).group(1))
        design = json.loads((ROOT / "shared/design/appearance.json").read_text())
        self.assertEqual(modes, design["proceduralBackgrounds"] + design["patterns"] + design["scenes"])
        labels = re.search(r'String\[\] backgroundNames\(\).*', (java / "Text.java").read_text(encoding="utf-8")).group(0)
        for language in re.findall(r'new String\[\] \{([^}]+)', labels):
            self.assertEqual(len(re.findall(r'"[^"]+"', language)), len(modes) + 1)
        mappings = re.findall(r'case "([^"]+)": pattern = R.drawable.(bg_\w+)', (java / "Appearance.java").read_text())
        self.assertEqual(len(mappings), 8)
        self.assertEqual(design["patterns"], [mode for mode, _ in mappings])
        for mode, resource in mappings:
            self.assertIn(mode, modes)
            import struct
            svg = ET.parse(ROOT / f"shared/design/mihrab/patterns/{mode}.svg").getroot()
            self.assertEqual(svg.get("viewBox"), "0 0 480 270")
            path = svg.find("{http://www.w3.org/2000/svg}path")
            self.assertTrue(path.get("d"))
            self.assertGreater(float(path.get("stroke-width")), 0)
            points = [float(value) for value in re.findall(r"-?\d+(?:\.\d+)?", path.get("d"))]
            self.assertGreaterEqual(min(points[::2]), 8, "Keep complete motifs inside the left edge")
            self.assertLessEqual(max(points[::2]), 472, "Keep complete motifs inside the right edge")
            self.assertGreaterEqual(min(points[1::2]), 8, "Do not crop motif tops")
            self.assertLessEqual(max(points[1::2]), 262, "Do not crop motif bottoms")
            png = (ROOT / f"platforms/android-tv/src/main/res/drawable-nodpi/{resource}.png").read_bytes()
            self.assertEqual(png[:8], b"\x89PNG\r\n\x1a\n")
            self.assertEqual(struct.unpack(">II", png[16:24]), (1920, 1080), "Home must not enlarge a preview-resolution mask")
            self.assertLess(len(png), 200000, "Static pattern masks must stay small")
            self.assertFalse((ROOT / f"platforms/android-tv/src/main/res/drawable/{resource}.xml").exists())

    def test_phone_package_and_home_guards(self):
        javac, java = shutil.which("javac"), shutil.which("java")
        self.assertIsNotNone(javac, "JDK 17 is required for local checks")
        with tempfile.TemporaryDirectory() as output:
            subprocess.run([javac, "-encoding", "UTF-8", "-d", output,
                str(ROOT / "installer/src/main/java/tv/miqat/installer/Safety.java"),
                str(ROOT / "installer/src/main/java/tv/miqat/installer/Setup.java"),
                str(ROOT / "tests/SafetyCheck.java")], check=True, capture_output=True)
            subprocess.run([java, "-cp", output, "tv.miqat.installer.SafetyCheck"], check=True, capture_output=True)

    def test_accessibility_recovery_preserves_other_services(self):
        with tempfile.TemporaryDirectory() as output:
            subprocess.run([shutil.which("javac"), "-encoding", "UTF-8", "-d", output,
                str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/AccessibilityRecovery.java"),
                str(ROOT / "tests/AccessibilityRecoveryCheck.java")], check=True, capture_output=True)
            subprocess.run([shutil.which("java"), "-cp", output, "tv.miqat.home.AccessibilityRecoveryCheck"],
                           check=True, capture_output=True)

    def test_theme_bounds_and_preset_contrast(self):
        import json
        import re
        source = ROOT / "platforms/android-tv/src/main/java/tv/miqat/home"
        native = re.findall(r'"([^"]+)"', re.search(r'PRESETS = \{([^}]+)', (source / "ThemeCatalog.java").read_text()).group(1))
        self.assertEqual(native, json.loads((ROOT / "shared/design/themes.json").read_text()))
        browser = re.search(r'const presets:.*? = \{([^}]+)', (ROOT / "site/src/scripts/appearance.ts").read_text()).group(1)
        self.assertEqual(native, ["mihrab", *[name.strip() for name in browser.split(",")], "custom"])
        self.assertEqual(len(native) - 1, 20, "Twenty built-in themes; imported Custom is separate")
        assets = ROOT / "shared/design/assets/themes"
        self.assertEqual(set(native[1:-1]), {path.stem for path in assets.glob("*.json")})
        labels = re.search(r'String\[\] themeNames\(\).*', (source / "Text.java").read_text(encoding="utf-8")).group(0)
        for language in re.findall(r'new String\[\] \{([^}]+)', labels):
            self.assertEqual(len(re.findall(r'"[^"]+"', language)), len(native))
        javac, java = shutil.which("javac"), shutil.which("java")
        runtime = core_runtime()
        with tempfile.TemporaryDirectory() as output:
            subprocess.run([javac, "-encoding", "UTF-8", "-cp", runtime, "-d", output,
                str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/ThemeSpec.java"),
                str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/ThemeCatalog.java"),
                str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/ThemeSurface.java"),
                str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/Tokens.java"),
                str(ROOT / "tests/ThemeCheck.java")], check=True, capture_output=True)
            subprocess.run([java, "-cp", output + os.pathsep + runtime, "tv.miqat.home.ThemeCheck"], check=True, capture_output=True)
            for path in assets.glob("*.json"):
                with self.subTest(theme=path.stem):
                    subprocess.run([java, "-cp", output + os.pathsep + runtime, "tv.miqat.home.ThemeCheck",
                                    path.read_text(encoding="utf-8")], check=True, capture_output=True)

    def test_remote_capture_waits_for_a_complete_press(self):
        with tempfile.TemporaryDirectory() as output:
            subprocess.run([shutil.which("javac"), "-encoding", "UTF-8", "-d", output,
                str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/ButtonPress.java"),
                str(ROOT / "tests/ButtonPressCheck.java")], check=True, capture_output=True)
            subprocess.run([shutil.which("java"), "-cp", output, "tv.miqat.home.ButtonPressCheck"], check=True, capture_output=True)

    def test_prayer_offsets_and_next_day_across_clock_changes(self):
        runtime = core_runtime()
        with tempfile.TemporaryDirectory() as output:
            out = Path(output)
            # Platform storage/clock/ICU and appearance are stubbed; Prefs, core and astronomy are real.
            sources = {
                "Context.java": "package android.content; public class Context { public static final int MODE_PRIVATE = 0; public SharedPreferences getSharedPreferences(String name, int mode) { throw new UnsupportedOperationException(); } }",
                "SharedPreferences.java": "package android.content; public interface SharedPreferences { int getInt(String k, int d); String getString(String k, String d); boolean getBoolean(String k, boolean d); Editor edit(); interface Editor { Editor putInt(String k, int v); Editor putString(String k, String v); Editor putBoolean(String k, boolean v); Editor remove(String k); void apply(); } }",
                "Log.java": "package android.util; public final class Log { public static int w(String tag, String message, Throwable error) { return 0; } }",
                "DateFormat.java": "package android.text.format; public class DateFormat { public static boolean is24HourFormat(android.content.Context c) { return true; } }",
                "TimeZone.java": "package android.icu.util; public class TimeZone { public static java.util.TimeZone getTimeZone(String id) { return java.util.TimeZone.getTimeZone(id); } }",
                "IslamicCalendar.java": "package android.icu.util; public class IslamicCalendar extends java.util.GregorianCalendar { public IslamicCalendar(java.util.TimeZone zone) { super(zone); } public static final int RAMADAN = 8; public enum CalculationType { ISLAMIC_UMALQURA } public void setCalculationType(CalculationType t) {} }",
                "Appearance.java": "package tv.miqat.home; final class Appearance { static String key(android.content.Context c) { return \"\"; } static boolean reduced(android.content.Context c) { return false; } static int cycleMinutes(android.content.Context c) { return 0; } }",
            }
            for name, source in sources.items():
                (out / name).write_text(source, encoding="utf-8")
            subprocess.run([shutil.which("javac"), "-encoding", "UTF-8", "-cp", runtime, "-d", output,
                *adhan_sources(),
                *(str(out / name) for name in sources),
                str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/PrayerMethod.java"),
                str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/PrayerDay.java"),
                *(str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home" / name) for name in
                  ("Prefs.java", "CityCatalog.java", "Tokens.java", "HomeLayout.java", "FavouriteChoice.java", "Reminders.java")),
                str(ROOT / "platforms/android-tv/src/androidTest/java/tv/miqat/home/PrayerDayCheck.java"),
                *(str(ROOT / "tests" / name) for name in ("PrefsCheck.java", "RemindersCheck.java"))], check=True, capture_output=True)
            subprocess.run([shutil.which("java"), "-cp", output + os.pathsep + runtime,
                "tv.miqat.home.PrayerDayCheck"], check=True, capture_output=True)
            subprocess.run([shutil.which("java"), "-cp", output + os.pathsep + runtime,
                "tv.miqat.home.PrefsCheck"], check=True, capture_output=True)
            subprocess.run([shutil.which("java"), "-cp", output + os.pathsep + runtime,
                "tv.miqat.home.RemindersCheck"], check=True, capture_output=True)

    def test_prayer_library_rounds_down(self):
        runtime = core_runtime()
        with tempfile.TemporaryDirectory() as output:
            subprocess.run([shutil.which('javac'), '-encoding', 'UTF-8', '-cp', runtime, '-d', output,
                *adhan_sources(), str(ROOT / 'platforms/android-tv/src/main/java/tv/miqat/home/PrayerMethod.java'),
                str(ROOT / 'tests/PrayerRoundingCheck.java')], check=True, capture_output=True)
            subprocess.run([shutil.which('java'), '-cp', output + os.pathsep + runtime,
                'tv.miqat.home.PrayerRoundingCheck'], check=True, capture_output=True)

    def test_system_filter_keeps_media_games_and_store(self):
        import os
        sdk = Path(os.environ.get("ANDROID_HOME", os.environ.get("ANDROID_SDK_ROOT", Path.home() / "AppData/Local/Android/Sdk")))
        android = sdk / "platforms/android-34/android.jar"
        self.assertTrue(android.is_file(), "Set ANDROID_HOME to an SDK with Android platform 34")
        with tempfile.TemporaryDirectory() as output:
            subprocess.run([shutil.which("javac"), "-encoding", "UTF-8", "-cp", str(android), "-d", output,
                str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/AppFilter.java"),
                str(ROOT / "tests/AppFilterCheck.java")], check=True, capture_output=True)
            subprocess.run([shutil.which("java"), "-cp", output, "tv.miqat.home.AppFilterCheck"], check=True, capture_output=True)

    def test_live_tv_prefers_hardware_and_digital_tuners(self):
        with tempfile.TemporaryDirectory() as output:
            subprocess.run([shutil.which("javac"), "-encoding", "UTF-8", "-d", output,
                str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/InputOrder.java"),
                str(ROOT / "tests/InputOrderCheck.java")], check=True, capture_output=True)
            subprocess.run([shutil.which("java"), "-cp", output, "tv.miqat.home.InputOrderCheck"], check=True, capture_output=True)

    def test_prayer_bar_stays_out_of_home_settings_sleep_and_saver(self):
        with tempfile.TemporaryDirectory() as output:
            subprocess.run([shutil.which("javac"), "-encoding", "UTF-8", "-d", output,
                str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/DockPolicy.java"),
                str(ROOT / "tests/DockPolicyCheck.java")], check=True, capture_output=True)
            subprocess.run([shutil.which("java"), "-cp", output, "tv.miqat.home.DockPolicyCheck"], check=True, capture_output=True)

    def test_home_favourite_replacement_and_navigation(self):
        runtime = core_runtime()
        with tempfile.TemporaryDirectory() as output:
            subprocess.run([shutil.which("javac"), "-encoding", "UTF-8", "-cp", runtime, "-d", output,
                str(ROOT / "platforms/android-tv/src/main/java/tv/miqat/home/FavouriteChoice.java"),
                str(ROOT / "tests/FavouriteChoiceCheck.java")], check=True, capture_output=True)
            subprocess.run([shutil.which("java"), "-cp", output + os.pathsep + runtime, "tv.miqat.home.FavouriteChoiceCheck"], check=True, capture_output=True)
