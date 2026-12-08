"""Device changes against a fake TV; never connects to ADB."""
import importlib.util
import json
import os
from pathlib import Path
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("device", ROOT / "tools" / "device.py")
device = importlib.util.module_from_spec(spec)
spec.loader.exec_module(device)


class GuardTest(unittest.TestCase):
    def test_core_packages_cannot_be_disabled(self):
        for package in ("android", "com.android.systemui", "com.android.ext.services",
                        "com.google.android.modulemetadata", "com.android.providers.media",
                        "com.android.vending", "tv.miqat.home", "android.ext.shared",
                        "com.google.android.sdksandbox", "com.android.location.fused",
                        "com.cltv.mal", "com.mediatek.tv.service", "com.mediatek.backgrounddetection", "com.vt.factory"):
            with self.subTest(package=package), self.assertRaises(ValueError):
                device.validate_disable(package)

    def test_shell_syntax_is_not_a_package(self):
        for package in ("com.example;reboot", "com.example\nreboot", "-x", "com.example app"):
            with self.subTest(package=package), self.assertRaises(ValueError):
                device.validate_package(package)

    def test_normal_optional_app_is_allowed(self):
        self.assertEqual(device.validate_disable("com.example.optional"), "com.example.optional")

    def test_factory_activity_cannot_be_home(self):
        for component in ("com.cvte.tv.hkcfac/.FactoryActivity", "mediatek.factorymenu.ui/.Main",
                          "com.android.tv.settings/.FallbackHome", "android/com.android.internal.app.ResolverActivity"):
            self.assertFalse(device.usable_home(component))


class FakeAdb:
    target = "test-tv"
    def __init__(self):
        self.enabled = {"com.google.android.apps.tv.launcherx", device.PACKAGE, "com.example.optional"}
        self.disabled = {"com.example.alreadyoff"}
        self.current_home = "com.google.android.apps.tv.launcherx/.Home"
        self.settings = {("secure", "enabled_accessibility_services"): "other.app/.Reader",
                         ("secure", "screensaver_components"): "com.google.android.apps.tv.dreamx/.Backdrop"}
        self.mutations = []
        self.reject_start = False
        self.reject_home = False
        self.wifi = "cname=com.android.settings"
        self.cvte = False
        self.input_services = "No services found"
        self.package_dump = None

    def shell(self, command):
        import shlex
        args = shlex.split(command)
        if args[:2] == ["content", "call"]: return "Bundle[{restored=true}]"
        if args[:2] == ["content", "insert"]: return ""
        if args[:2] == ["pm", "grant"]: return ""
        if args[:2] == ["appops", "set"]: return ""
        if args[:2] == ["getprop", "ro.serialno"]:
            return "fake-device"
        if args[:2] == ["getprop", "ro.build.version.sdk"]:
            return "30"
        if args[0] == "getprop":
            return "fake"
        if args[:3] == ["pm", "list", "packages"]:
            names = self.disabled if "-d" in args else self.enabled if "-e" in args else self.enabled | self.disabled
            if self.cvte:
                names = names | {"com.cvte.tv.api.impl"}
            return "\n".join("package:" + p for p in sorted(names))
        if args[:3] == ["cmd", "package", "resolve-activity"]:
            return self.current_home
        if args[:3] == ["cmd", "package", "query-activities"]:
            return self.current_home + "\n" + device.HOME
        if args[:3] == ["cmd", "package", "query-services"]:
            return self.input_services
        if args[:2] == ["settings", "list"]:
            return "\n".join(k + "=" + v for (ns, k), v in self.settings.items() if ns == args[2])
        if args[:2] == ["settings", "get"]:
            return self.settings.get((args[2], args[3]), "null")
        if args[:2] == ["dumpsys", "wifi"]:
            return self.wifi
        if args[:2] == ["dumpsys", "package"]:
            return self.package_dump if self.package_dump is not None else "Package [" + args[-1] + "]"
        if args[:2] == ["dumpsys", "activity"]:
            return "mResumedActivity: ActivityRecord{0 " + self.current_home + "}"
        if args[:3] == ["am", "start", "-W"]:
            if self.reject_start:
                return "Error: Activity not started"
            return "Status: ok\nActivity: " + args[-1]
        self.mutations.append(command)
        if args[:3] == ["cmd", "package", "set-home-activity"]:
            if not self.reject_home or args[-1] != device.HOME:
                self.current_home = args[-1]
            return "Success"
        if args[:2] == ["pm", "disable-user"]:
            self.enabled.discard(args[-1])
            self.disabled.add(args[-1])
            return args[-1] + " new state: disabled-user"
        if args[:2] == ["pm", "enable"]:
            self.disabled.discard(args[-1])
            self.enabled.add(args[-1])
            return args[-1] + " new state: enabled"
        if args[:2] == ["settings", "put"]:
            self.settings[(args[2], args[3])] = args[4]
            return ""
        if args[:2] == ["settings", "delete"]:
            self.settings.pop((args[2], args[3]), None)
            return ""
        raise AssertionError("Unexpected fake-TV command: " + command)


class RecoveryTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.adb = FakeAdb()
        self.tv = device.Device(self.adb, Path(self.folder.name))

    def test_cleanup_leaves_inputs_and_unconfirmed_packages_enabled(self):
        package = "com.example.optional"
        for services, dump in (
            (package + "/.Input", "Package [" + package + "]"),
            ("Unknown command", "Package [" + package + "]"),
            ("No services found", "Can't find service: package"),
            ("No services found", "Package [" + package + "]\nandroid.permission.BIND_TV_INPUT"),
        ):
            with self.subTest(services=services, dump=dump), self.assertRaises(ValueError):
                self.adb.input_services, self.adb.package_dump = services, dump
                self.tv.disable(package)
        self.assertIn(package, self.adb.enabled)
        self.assertFalse(self.adb.mutations)
        self.assertFalse(self.tv.path.exists())

    def test_backup_retry_preserves_original_state(self):
        first = self.tv.backup()
        self.adb.current_home = device.HOME
        self.assertEqual(self.tv.backup()["home"], first["home"])
        self.assertIn("com.example.alreadyoff", first["disabled"])

    def ios_backup(self, **replacements):
        default = {"version": 2, "device": self.tv.identity(), "home": "com.vendor.home/.Main",
                   "homeChanged": True, "remoteAdded": True, "enabledBySetup": True, "enabled": "0"}
        actual = os.environ.get("MIQAT_IOS_RECOVERY_FIXTURE")
        if actual:
            default = json.loads(Path(actual).read_text(encoding="utf-8"))
        device.atomic_json(self.tv.path, {**default, **replacements})

    def test_ios_backup_restores_only_its_own_changes(self):
        self.ios_backup()
        self.adb.current_home = "tv.miqat.home/tv.miqat.home.MainActivity"
        services = ("secure", "enabled_accessibility_services")
        enabled = ("secure", "accessibility_enabled")
        self.adb.settings.update({services: device.PACKAGE + "/.RemoteKeys", enabled: "1"})
        self.tv.restore()
        self.assertEqual(self.adb.current_home, "com.vendor.home/.Main")
        self.assertNotIn(services, self.adb.settings)
        self.assertEqual(self.adb.settings[enabled], "0")
        self.assertFalse(any(command.startswith("pm ") or "restore_remote" in command
                             for command in self.adb.mutations))

    def test_ios_backup_preserves_later_home_and_accessibility_services(self):
        self.ios_backup()
        independent = "com.user.home/.Home"
        self.adb.current_home = independent
        services = ("secure", "enabled_accessibility_services")
        enabled = ("secure", "accessibility_enabled")
        self.adb.settings.update({services: "new.app/.Reader:" + device.PACKAGE + "/tv.miqat.home.RemoteKeys",
                                  enabled: "1"})
        self.tv.restore()
        self.assertEqual(self.adb.current_home, independent)
        self.assertEqual(self.adb.settings[services], "new.app/.Reader")
        self.assertEqual(self.adb.settings[enabled], "1")

    def test_ios_cleanup_backup_reenables_only_recorded_disabled_apps(self):
        previously_allowed = "com.mediatek.tv.service"
        self.ios_backup(homeChanged=False, remoteAdded=False, enabledBySetup=False,
                        disabledBySetup=["com.example.optional", previously_allowed])
        self.adb.enabled.remove("com.example.optional")
        self.adb.disabled.update(("com.example.optional", previously_allowed))
        self.tv.restore()
        self.assertIn("com.example.optional", self.adb.enabled)
        self.assertIn(previously_allowed, self.adb.enabled)
        self.assertIn("com.example.alreadyoff", self.adb.disabled)

    def test_ios_backup_wrong_tv_or_unsafe_input_changes_nothing(self):
        for override in ({"device": "wrong-tv"}, {"home": "android/.FallbackHome"},
                         {"remoteAdded": "true"}, {"services": "other.app/.Reader\nreboot"},
                         {"disabledBySetup": ["com.android.systemui"]}):
            with self.subTest(override=override):
                self.ios_backup(**override)
                with self.assertRaises(ValueError):
                    self.tv.restore()
                self.assertEqual(self.adb.mutations, [])

    def test_failed_start_keeps_previous_launcher(self):
        self.adb.reject_start = True
        with self.assertRaises(RuntimeError):
            self.tv.activate(exclusive=True)
        self.assertIn("com.google.android.apps.tv.launcherx", self.adb.enabled)
        self.assertFalse(any("disable-user" in cmd for cmd in self.adb.mutations))

    def test_failed_home_switch_does_not_disable_stock(self):
        self.adb.reject_home = True
        with self.assertRaises(RuntimeError):
            self.tv.activate(exclusive=True)
        self.assertIn("com.google.android.apps.tv.launcherx", self.adb.enabled)

    def test_existing_home_update_keeps_previous_cleanup_and_service(self):
        self.tv.activate(exclusive=True)
        self.tv.configure()
        self.tv.disable("com.example.optional")
        enabled, disabled, settings = set(self.adb.enabled), set(self.adb.disabled), dict(self.adb.settings)
        shell = self.adb.shell
        starts = []
        def sleeping_tv(command):
            if command.startswith("am start -W"):
                starts.append(command)
                if len(starts) == 2: return "Error: Activity did not become visible"
            return shell(command)
        self.adb.shell = sleeping_tv
        self.tv.activate()
        self.assertEqual(len(starts), 1)
        self.assertEqual(self.adb.current_home, device.HOME)
        self.assertEqual(self.adb.enabled, enabled)
        self.assertEqual(self.adb.disabled, disabled)
        self.assertEqual(self.adb.settings, settings)

    def test_exclusive_home_then_restore(self):
        original = self.adb.current_home
        self.tv.activate(exclusive=True)
        self.assertEqual(self.adb.current_home, device.HOME)
        self.assertIn("com.google.android.apps.tv.launcherx", self.adb.disabled)
        self.tv.restore()
        self.assertEqual(self.adb.current_home, original)
        self.assertIn("com.example.alreadyoff", self.adb.disabled)
        self.assertEqual(self.adb.settings[("secure", "enabled_accessibility_services")], "other.app/.Reader")

    def test_wifi_owner_is_never_disabled(self):
        package = "com.google.android.tungsten.setupwraith"
        self.adb.enabled.add(package)
        self.adb.wifi = "cname=" + package
        with self.assertRaises(ValueError):
            self.tv.disable(package)
        self.assertIn(package, self.adb.enabled)

    def test_cvte_home_stays_enabled(self):
        self.adb.cvte = True
        with self.assertRaises(ValueError):
            self.tv.activate(exclusive=True)
        self.assertFalse(any("disable-user" in cmd for cmd in self.adb.mutations))

    def test_failed_backup_changes_nothing(self):
        import unittest.mock
        with unittest.mock.patch.object(device, "atomic_json", side_effect=OSError("disk full")):
            with self.assertRaises(OSError):
                self.tv.activate(exclusive=True)
        self.assertEqual(self.adb.mutations, [])

    def test_setting_restore_preserves_later_user_choice(self):
        self.tv.change_setting("secure", "screensaver_components", "tv.miqat.home/.MiqatDream")
        self.adb.settings[("secure", "screensaver_components")] = "other.dream/.Dream"
        self.tv.restore()
        self.assertEqual(self.adb.settings[("secure", "screensaver_components")], "other.dream/.Dream")

    def test_selected_screensaver_stays_enabled(self):
        self.adb.enabled.add("com.google.android.apps.tv.dreamx")
        with self.assertRaises(ValueError): self.tv.disable("com.google.android.apps.tv.dreamx")
        self.assertFalse(self.adb.mutations)

    def test_corrupt_recovery_file_changes_nothing(self):
        record = self.tv.backup()
        record["packages_changed"] = ["com.example;reboot"]
        device.atomic_json(self.tv.path, record)
        with self.assertRaises(ValueError): self.tv.restore()
        self.assertFalse(self.adb.mutations)

    def test_restore_keeps_accessibility_services_added_later(self):
        self.tv.configure()
        self.adb.settings[("secure", "enabled_accessibility_services")] += ":new.app/.Reader"
        self.tv.restore()
        self.assertEqual(self.adb.settings[("secure", "enabled_accessibility_services")], "other.app/.Reader:new.app/.Reader")
        self.assertEqual(self.adb.settings[("secure", "accessibility_enabled")], "1")

    def test_setting_disconnect_after_write_remains_recoverable(self):
        original = self.adb.settings[("secure", "screensaver_components")]
        shell = self.adb.shell
        def disconnected(command):
            result = shell(command)
            if command.startswith("settings put secure screensaver_components "):
                raise RuntimeError("Connection lost after TV applied the setting")
            return result
        self.adb.shell = disconnected
        with self.assertRaises(RuntimeError):
            self.tv.change_setting("secure", "screensaver_components", "tv.miqat.home/.MiqatDream")
        self.adb.shell = shell
        self.tv.restore()
        self.assertEqual(self.adb.settings[("secure", "screensaver_components")], original)

    def test_repeated_configure_keeps_later_screensaver_choice(self):
        self.tv.configure()
        self.adb.settings[("secure", "screensaver_components")] = "other.dream/.Dream"
        self.tv.configure()
        self.tv.restore()
        self.assertEqual(self.adb.settings[("secure", "screensaver_components")], "other.dream/.Dream")

    def test_optional_vendor_grant_failure_keeps_prayer_service(self):
        shell = self.adb.shell
        def unsupported(command):
            if command.startswith("appops set "): raise RuntimeError("Unknown operation")
            return shell(command)
        self.adb.shell = unsupported
        import unittest.mock
        with unittest.mock.patch("sys.stderr"):
            self.tv.configure()
        self.assertIn(device.PACKAGE + "/.RemoteKeys", self.adb.settings[("secure", "enabled_accessibility_services")])

    def test_imported_setting_order_does_not_leave_accessibility_on(self):
        self.adb.settings[("secure", "enabled_accessibility_services")] = ""
        self.adb.settings[("secure", "accessibility_enabled")] = "0"
        self.tv.configure()
        record = self.tv.backup()
        record["settings_changed"] = dict(reversed(list(record["settings_changed"].items())))
        device.atomic_json(self.tv.path, record)
        self.tv.restore()
        self.assertEqual(self.adb.settings[("secure", "enabled_accessibility_services")], "")
        self.assertEqual(self.adb.settings[("secure", "accessibility_enabled")], "0")

    def test_partial_handover_rolls_back(self):
        self.adb.enabled.add("com.gathin.tvhome")
        original = self.adb.current_home
        shell = self.adb.shell
        def fail_one(command):
            if command == "pm disable-user --user 0 com.google.android.apps.tv.launcherx":
                return "Error: not allowed"
            return shell(command)
        self.adb.shell = fail_one
        with self.assertRaises(RuntimeError): self.tv.activate(exclusive=True)
        self.assertEqual(self.adb.current_home, original)
        self.assertIn("com.gathin.tvhome", self.adb.enabled)
        self.assertIn("com.google.android.apps.tv.launcherx", self.adb.enabled)

class InstallCommandTest(unittest.TestCase):
    def test_default_and_selected_apk_reach_the_guarded_install_flow(self):
        from unittest.mock import patch
        default = ROOT / 'platforms/android-tv/build/outputs/apk/debug/app-debug.apk'
        for options, expected in [([], default), (['--apk', 'selected.apk'], Path('selected.apk'))]:
            with self.subTest(options=options), tempfile.TemporaryDirectory() as folder:
                with patch.object(device, 'Adb') as adb, patch.object(device, 'Device') as tv, \
                        patch.object(Path, 'is_file', return_value=True), patch('sys.stdout'):
                    adb.return_value.run.side_effect = ['device', 'Success']
                    adb.return_value.shell.return_value = '30'
                    self.assertEqual(device.main(['--tv', 'test-tv', '--backup-dir', folder, 'install', *options]), 0)
                    adb.return_value.run.assert_called_with('install', '-r', str(expected.resolve()), timeout=180)
                    tv.return_value.backup.assert_called_once_with()
                    tv.return_value.activate.assert_called_once_with(False)


class ThemeCommandTest(unittest.TestCase):
    def test_json_theme_passes_intact_and_requires_save_confirmation(self):
        import shlex
        from unittest.mock import patch
        document = b'{\r\n  "version": 1,\r\n  "background": "panorama", "lighting": 35\r\n}'
        document = document.ljust(device.THEME_MAX_BYTES)
        calls = []
        class ThemeAdb:
            target = "test-tv"
            reply = "Bundle[{saved=true}]"
            def __init__(self, *args): pass
            def run(self, *args): return "device"
            def shell(self, command):
                calls.append(command)
                parts = shlex.split(command)
                if parts[:2] == ["content", "call"]:
                    self_outer.assertEqual(parts[parts.index("--arg") + 1], document.decode("utf-8"))
                    return self.reply
                return "Status: ok"
        self_outer = self
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "theme.json"
            path.write_bytes(document)
            with patch.object(device, "Adb", ThemeAdb), patch("sys.stdout"), patch("sys.stderr"):
                self.assertEqual(device.main(["--tv", "test-tv", "theme", str(path)]), 0)
                self.assertTrue(any(c.startswith("am start") for c in calls))
                calls.clear()
                ThemeAdb.reply = "usage: content\n[ERROR] Binding not well formed"
                self.assertEqual(device.main(["--tv", "test-tv", "theme", str(path)]), 1)
                self.assertFalse(any(c.startswith("am start") for c in calls))

    def test_theme_leaves_duplicate_keys_and_schema_validation_to_tv(self):
        from io import StringIO
        import shlex
        from unittest.mock import patch
        documents = (
            br'{"version":1,"\u0076ersion":1}',
            br'{"version":1,"colors":{"gold-400":"#8EDBD2","gold\u002d400":"#FFFFFF"}}',
            b'{"version":2}',
            b"""{"version":1,"unknown":"TV's setting"}""",
        )
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "theme.json"
            args = ["--tv", "test-tv", "--backup-dir", folder, "theme", str(path)]
            for document in documents:
                with self.subTest(document=document), patch.object(device, "Adb") as adb, \
                        patch.object(device, "Device") as tv, patch("sys.stderr", new_callable=StringIO) as error:
                    path.write_bytes(document)
                    adb.return_value.run.return_value = "device"
                    adb.return_value.shell.return_value = "Bundle[{saved=false}]"
                    self.assertEqual(device.main(args), 1)
                    adb.return_value.shell.assert_called_once()
                    command = shlex.split(adb.return_value.shell.call_args.args[0])
                    self.assertEqual(command[-2:], ["--arg", document.decode("utf-8")])
                    self.assertIn("TV did not save the theme: Bundle[{saved=false}]", error.getvalue())
                    tv.return_value.start.assert_not_called()

    def test_theme_rejects_invalid_files_before_importing(self):
        from io import StringIO
        from unittest.mock import patch
        failures = (
            (b' ' * (device.THEME_MAX_BYTES + 1), "Theme is too large"),
            (b'\xff', "invalid start byte"),
            (b'{"version":1}\0', "Theme contains a NUL character"),
            (b'\xef\xbb\xbf{"version":1}', "Unexpected UTF-8 BOM"),
            (b'{"version":}', "Expecting value"),
            (b'{"version":1} {}', "Extra data"),
            (b'{"version":NaN}', "Invalid JSON constant: NaN"),
            (b'{"version":Infinity}', "Invalid JSON constant: Infinity"),
            (b'{"version":-Infinity}', "Invalid JSON constant: -Infinity"),
        )
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "theme.json"
            args = ["--tv", "test-tv", "--backup-dir", folder, "theme", str(path)]
            for data, message in failures:
                with self.subTest(message=message), patch.object(device, "Adb") as adb, \
                        patch.object(device, "Device") as tv, patch("sys.stderr", new_callable=StringIO) as error:
                    path.write_bytes(data)
                    adb.return_value.run.return_value = "device"
                    adb.return_value.shell.return_value = "Bundle[{saved=true}]"
                    self.assertEqual(device.main(args), 1)
                    self.assertIn(message, error.getvalue())
                    adb.return_value.shell.assert_not_called()
                    tv.return_value.start.assert_not_called()


if __name__ == "__main__":
    unittest.main()
