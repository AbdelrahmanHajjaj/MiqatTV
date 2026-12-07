package tv.miqat.companion;

import android.app.*;
import android.content.*;

import org.json.*;

import tv.miqat.core.ReminderEvent;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Private isolated preferences/files; no TV or audible playback. */
final class PhoneCustomCheck {
    static void run(Instrumentation test) throws Exception {
        Context base = test.getTargetContext().createDeviceProtectedStorageContext();
        File directory =
                Files.createTempDirectory(base.getFilesDir().toPath(), "custom-check-").toFile();
        String key = directory.getName();
        Context c =
                new ContextWrapper(base) {
                    @Override
                    public Context createDeviceProtectedStorageContext() {
                        return this;
                    }

                    @Override
                    public File getFilesDir() {
                        return directory;
                    }

                    @Override
                    public android.content.SharedPreferences getSharedPreferences(
                            String name, int mode) {
                        return base.getSharedPreferences(key + name, mode);
                    }
                };
        try {
            PhoneStore current = PhoneStore.read(c);
            PhoneUiCheck.check(current.value("display.clock").equals("12"),
                    "Fresh phone settings must default to a 12-hour clock");
            Calendar noon = new GregorianCalendar(current.zone());
            noon.clear(); noon.set(2026, 10, 21, 12, 5);
            PhoneUiCheck.check(PhoneTime.formatter(c, current, Locale.US).format(noon.getTime())
                            .equals("12:05 PM"), "Default clock must include its day period");
            current.changed(Collections.singletonMap("display.clock", "24")).save(c);
            PhoneUiCheck.check(PhoneStore.read(c).value("display.clock").equals("24"),
                    "A saved 24-hour preference must survive reopening");
            Map<String, String> old = new LinkedHashMap<>(current.values);
            old.keySet().retainAll(current.data.idsAt(1));
            old.put("display.clock", "24");
            old.put("reminders.voice", "alafasy");
            old.put("reminders.volume", "35");
            old.put("call.fajr.voice", "inherit");
            PhoneStore.preferences(c)
                    .edit()
                    .putString(
                            "settings",
                            new JSONObject()
                                    .put("version", 1)
                                    .put("values", new JSONObject(old))
                                    .toString())
                    .commit();
            PhoneStore migrated = PhoneStore.read(c);
            PhoneUiCheck.check(
                    migrated.value("display.clock").equals("24")
                            && migrated.value("call.fajr.voice").equals("inherit")
                            && migrated.volume == 35
                            && migrated.value("reminders.voice").equals("almalki")
                            && migrated.number("call.fajr.weekdays") == 127
                            && migrated.value("call.fajr.default-audio").equals("true"),
                    "v1 settings/default migration");
            old.remove("reminders.volume");
            PhoneStore.preferences(c)
                    .edit()
                    .putString(
                            "settings",
                            new JSONObject()
                                    .put("version", 1)
                                    .put("values", new JSONObject(old))
                                    .toString())
                    .commit();
            LanCheck.rejects(() -> PhoneStore.read(c));
            Map<String, String> versionTwo = new LinkedHashMap<>(migrated.values);
            versionTwo.keySet().retainAll(migrated.data.idsAt(2));
            PhoneStore.preferences(c)
                    .edit()
                    .putString(
                            "settings",
                            new JSONObject()
                                    .put("version", 2)
                                    .put("values", new JSONObject(versionTwo))
                                    .toString())
                    .commit();
            PhoneStore upgraded = PhoneStore.read(c);
            PhoneUiCheck.check(
                    upgraded.value("reminders.full-screen").equals("false")
                            && upgraded.volume == 35
                            && upgraded.values.entrySet().containsAll(versionTwo.entrySet()),
                    "v2 upgrade lost settings or enabled an unrequested full-screen alert");
            versionTwo.remove("reminders.volume");
            PhoneStore.preferences(c)
                    .edit()
                    .putString(
                            "settings",
                            new JSONObject()
                                    .put("version", 2)
                                    .put("values", new JSONObject(versionTwo))
                                    .toString())
                    .commit();
            LanCheck.rejects(() -> PhoneStore.read(c));
            migrated.save(c);
            Map<String, String> edits = new LinkedHashMap<>();
            for (String prayer : PhoneStore.PRAYERS)
                if (!prayer.equals("sunrise")) edits.put("call." + prayer + ".mode", "off");
            edits.put("call.fajr.mode", "adhan");
            edits.put("call.fajr.weekdays", "1");
            edits.put("prayer.zone", "Africa/Cairo");
            edits.put("call.fajr.default-audio", "false");
            edits.put("call.fajr.volume", "15");
            edits.put("call.fajr.duration", "30");
            PhoneStore sunday = migrated.changed(edits);
            PhoneUiCheck.check(
                    sunday.audioVolume(0) == 15
                            && sunday.audioDuration(0) == 30
                            && sunday.audioVolume(2) == 35,
                    "Per-prayer audio override leaked");
            Calendar day = new GregorianCalendar(sunday.zone());
            day.clear();
            day.set(2026, 10, 19, 0, 0);
            long now = day.getTimeInMillis();
            double[][] days = new double[8][6];
            for (int d = 0; d < 8; d++) {
                for (int prayer = 0; prayer < 6; prayer++)
                    days[d][prayer] = day.getTimeInMillis() + (5 + prayer * 2) * 3600000.0;
                day.add(Calendar.DATE, 1);
            }
            ReminderEvent next = sunday.nextEvent(days, now, new String[0]);
            day.setTimeInMillis((long) next.getPrayerTime());
            PhoneUiCheck.check(
                    day.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY
                            && next.getTime() > now + 2 * 86400000L,
                    "Weekday schedule did not plan the next week");
            edits.clear();
            edits.put("quiet.enabled", "true");
            edits.put("quiet.start", "0");
            edits.put("quiet.end", "0");
            edits.put("quiet.mode", "off");
            PhoneStore quiet = sunday.changed(edits);
            PhoneUiCheck.check(
                    !quiet.anyAlerts() && quiet.nextEvent(days, now, new String[0]) == null,
                    "Suppressed events repeatedly rearmed");
            edits.put("quiet.mode", "vibration");
            PhoneUiCheck.check(
                    sunday.changed(edits).eventMode(next) == 3, "Quiet vibration mode not applied");
            PhoneUiCheck.check(
                    PhoneAlarms.requiredNotices(sunday.changed(edits))
                            .equals(Collections.singleton(new PhoneAlarms.NoticeChannel(PhoneAlarms.VIBRATION))),
                    "All-day quiet hours required unused sound channels");
            edits.clear();
            edits.put("call.fajr.mode", "vibration");
            edits.put("call.fajr.before", "5");
            PhoneUiCheck.check(
                    PhoneAlarms.requiredNotices(sunday.changed(edits))
                            .equals(Collections.singleton(new PhoneAlarms.NoticeChannel(PhoneAlarms.VIBRATION))),
                    "Vibration reminders required an audible channel");
            Map<String, String> versionThirteen = new LinkedHashMap<>(migrated.values);
            versionThirteen.keySet().retainAll(migrated.data.idsAt(13));
            versionThirteen.put("call.fajr.before", "7");
            versionThirteen.put("call.dhuhr.before", "0");
            PhoneStore.preferences(c).edit().putString("settings", new JSONObject()
                    .put("version", 13).put("values", new JSONObject(versionThirteen)).toString()).commit();
            PhoneStore alertUpgrade = PhoneStore.read(c).changed(Map.of("reminders.before", "15"));
            PhoneUiCheck.check(alertUpgrade.before[0] == 7 && alertUpgrade.before[1] == 0 && alertUpgrade.before[2] == 15
                    && alertUpgrade.changed(Map.of("call.dhuhr.before", "0")).before[2] == 0,
                    "Upgrade or default reminder edits replaced a saved per-prayer lead");
            checkSpokenChannels(c, alertUpgrade);
            Map<String, String> versionFourteen = new LinkedHashMap<>(alertUpgrade.values);
            versionFourteen.keySet().retainAll(alertUpgrade.data.idsAt(15));
            versionFourteen.remove("appearance.lighting");
            versionFourteen.remove("appearance.cycle");
            versionFourteen.put("reminders.spoken", "true");
            PhoneUiCheck.check(PhoneStore.preferences(c).edit().putString("settings", new JSONObject()
                    .put("version", 14).put("values", new JSONObject(versionFourteen)).toString()).commit(),
                    "Could not save the Prayer alerts schema fixture");
            PhoneStore lightingUpgrade = PhoneStore.read(c);
            PhoneUiCheck.check(lightingUpgrade.values.entrySet().containsAll(versionFourteen.entrySet())
                    && lightingUpgrade.number("appearance.lighting") == 35
                    && lightingUpgrade.number("appearance.cycle") == 0,
                    "Lighting upgrade lost saved Prayer alerts or failed to add appearance defaults");
            lightingUpgrade.changed(Map.of("appearance.lighting", "36", "appearance.cycle", "15")).save(c);
            PhoneStore savedLighting = PhoneStore.read(c);
            PhoneUiCheck.check(savedLighting.values.entrySet().containsAll(versionFourteen.entrySet())
                    && savedLighting.number("appearance.lighting") == 36
                    && savedLighting.number("appearance.cycle") == 15,
                    "Saving lighting or rotation changed settings migrated from version 14");
            Map<String, String> versionFifteen = new LinkedHashMap<>(savedLighting.values);
            versionFifteen.keySet().retainAll(savedLighting.data.idsAt(16));
            versionFifteen.remove("reminders.close");
            PhoneUiCheck.check(PhoneStore.preferences(c).edit().putString("settings", new JSONObject()
                    .put("version", 15).put("values", new JSONObject(versionFifteen)).toString()).commit(),
                    "Could not save the lighting schema fixture");
            PhoneStore closeUpgrade = PhoneStore.read(c);
            PhoneUiCheck.check(closeUpgrade.values.entrySet().containsAll(versionFifteen.entrySet())
                    && closeUpgrade.number("reminders.close") == 0,
                    "The close timer upgrade lost saved appearance or Prayer alerts");
            closeUpgrade.changed(Map.of("reminders.close", "5")).save(c);
            PhoneStore savedClose = PhoneStore.read(c);
            PhoneUiCheck.check(savedClose.values.entrySet().containsAll(versionFifteen.entrySet())
                    && savedClose.number("reminders.close") == 5,
                    "Saving the close timer changed settings migrated from version 15");
            Map<String, String> versionSixteen = new LinkedHashMap<>(savedClose.values);
            versionSixteen.keySet().retainAll(savedClose.data.idsAt(17));
            versionSixteen.keySet().removeAll(Set.of("appearance.countdown", "appearance.position",
                    "appearance.prayers", "appearance.mihrab-opacity"));
            PhoneUiCheck.check(PhoneStore.preferences(c).edit().putString("settings", new JSONObject()
                    .put("version", 16).put("values", new JSONObject(versionSixteen)).toString()).commit(),
                    "Could not save the close timer schema fixture");
            PhoneStore layoutUpgrade = PhoneStore.read(c);
            PhoneUiCheck.check(layoutUpgrade.values.entrySet().containsAll(versionSixteen.entrySet())
                    && layoutUpgrade.value("appearance.countdown").equals("mihrab")
                    && layoutUpgrade.value("appearance.position").equals("auto")
                    && layoutUpgrade.value("appearance.prayers").equals("all")
                    && layoutUpgrade.number("appearance.mihrab-opacity") == 85,
                    "The Home layout upgrade lost saved settings or failed to add layout defaults");
            Map<String, String> layoutEdits = Map.of("appearance.countdown", "compact", "appearance.position", "bottom",
                    "appearance.prayers", "both", "appearance.mihrab-opacity", "70");
            layoutUpgrade.changed(layoutEdits).save(c);
            PhoneStore savedLayout = PhoneStore.read(c);
            PhoneUiCheck.check(savedLayout.values.entrySet().containsAll(versionSixteen.entrySet())
                    && savedLayout.values.entrySet().containsAll(layoutEdits.entrySet())
                    && new JSONObject(PhoneStore.preferences(c).getString("settings", "")).getInt("version") == savedLayout.data.version,
                    "Saving Home layout changed settings migrated from version 16 or failed to persist the new schema");
            Map<String, String> versionSeventeen = new LinkedHashMap<>(savedLayout.values);
            versionSeventeen.keySet().retainAll(savedLayout.data.idsAt(18));
            versionSeventeen.remove(PhoneTheme.STORAGE);
            versionSeventeen.put("appearance.preset", "aurora");
            versionSeventeen.put("appearance.theme", "aurora");
            versionSeventeen.put("appearance.background", "golden_coast");
            JSONObject layoutRecord = new JSONObject().put("version", 17).put("values", new JSONObject(versionSeventeen));
            PhoneUiCheck.check(PhoneStore.preferences(c).edit().putString("settings", layoutRecord.toString()).commit(),
                    "Could not save the Home layout schema fixture");
            PhoneStore paletteUpgrade = PhoneStore.read(c);
            PhoneUiCheck.check(paletteUpgrade.values.entrySet().containsAll(versionSeventeen.entrySet())
                    && paletteUpgrade.value(PhoneTheme.STORAGE).isEmpty(),
                    "The palette upgrade lost saved settings or failed to add an empty palette");
            String palette = new JSONObject().put("version", 1).put("background", "panorama")
                    .put("colors", new JSONObject().put("gold-400", "#8EDBD2")).toString();
            Map<String, String> paletteEdits = Map.of("appearance.theme", "custom", PhoneTheme.STORAGE, palette);
            paletteUpgrade.changed(paletteEdits).save(c);
            Map<String, String> expected = new LinkedHashMap<>(versionSeventeen);
            expected.putAll(paletteEdits);
            PhoneStore savedPalette = PhoneStore.read(c);
            PhoneUiCheck.check(savedPalette.values.entrySet().containsAll(expected.entrySet())
                    && savedPalette.recipeTheme(savedPalette.value("appearance.theme")).equals("aurora")
                    && savedPalette.background().equals("golden_coast")
                    && savedPalette.colors().getString("gold-400").equals("#8EDBD2")
                    && new JSONObject(PhoneStore.preferences(c).getString("settings", "")).getInt("version") == savedPalette.data.version,
                    "Reopening the Custom palette changed settings migrated from version 17");
            checkRetiredChoice(c);
            PhoneUiCheck.check(PhoneStore.preferences(c).edit().putString("settings",
                    layoutRecord.put("version", 18).toString()).commit(), "Could not save the incomplete palette fixture");
            LanCheck.rejects(() -> PhoneStore.read(c));
            Map<String, String> versionThree = new LinkedHashMap<>(migrated.values);
            versionThree.keySet().retainAll(migrated.data.idsAt(3));
            versionThree.put("reminders.duration", "60");
            versionThree.put("call.fajr.mode", "vibration");
            versionThree.put("quiet.enabled", "true");
            PhoneStore.preferences(c).edit().putString("settings", new JSONObject()
                    .put("version", 3).put("values", new JSONObject(versionThree)).toString()).commit();
            PhoneStore fourth = PhoneStore.read(c);
            PhoneUiCheck.check(fourth.values.entrySet().containsAll(versionThree.entrySet())
                    && fourth.audioPercent(0) == 100 && fourth.audioDuration(0) == 60
                    && fourth.vibrate(0), "v3 upgrade lost legacy sound, seconds or quiet settings");
            Calendar legacyNoon = new GregorianCalendar(fourth.zone());
            legacyNoon.clear();legacyNoon.set(2026, 10, 22, 12, 0);
            ReminderEvent legacyVibration = new ReminderEvent("legacy-vibration", "call", 0,
                    legacyNoon.getTimeInMillis(), legacyNoon.getTimeInMillis());
            PhoneUiCheck.check(fourth.eventMode(legacyVibration) == 3 && fourth.eventVibrate(legacyVibration),
                    "Legacy vibration-only mode lost haptic output after upgrade");
            fourth.save(c);
            PhoneUiCheck.check(new JSONObject(PhoneStore.preferences(c).getString("settings", "")).getInt("version") == fourth.data.version,
                    "Updated settings did not persist the new schema");
            Map<String, String> versionFour = new LinkedHashMap<>(fourth.values);
            versionFour.keySet().retainAll(fourth.data.idsAt(4));
            versionFour.put("appearance.theme", "frost");
            versionFour.put("reminders.enabled", "false");
            PhoneStore.preferences(c).edit().putString("settings", new JSONObject()
                    .put("version", 4).put("values", new JSONObject(versionFour)).toString()).commit();
            PhoneStore fifth = PhoneStore.read(c);
            PhoneUiCheck.check(fifth.values.entrySet().containsAll(versionFour.entrySet())
                    && fifth.value("appearance.home-background").equals("true"),
                    "v4 upgrade lost saved settings while adding the home background");
            fifth.changed(Collections.singletonMap("appearance.home-background", "false")).save(c);
            PhoneUiCheck.check(PhoneStore.read(c).value("appearance.home-background").equals("false"),
                    "Home background opt-out was not preserved");
            Map<String, String> versionFive = new LinkedHashMap<>(PhoneStore.read(c).values);
            versionFive.keySet().retainAll(fifth.data.idsAt(5));
            versionFive.put("prayer.travel-refresh", "true");
            PhoneStore.preferences(c).edit().putString("settings", new JSONObject()
                    .put("version", 5).put("values", new JSONObject(versionFive)).toString()).commit();
            PhoneStore sixth = PhoneStore.read(c);
            PhoneUiCheck.check(sixth.values.entrySet().containsAll(versionFive.entrySet())
                            && sixth.value("prayer.background-location").equals("false"),
                    "Upgrade must preserve foreground travel without granting background consent");
            sixth.save(c);
            PhoneUiCheck.check(PhoneStore.read(c).value("prayer.background-location").equals("false"),
                    "Background location must remain off after persisting migration");
            Map<String, String> versionSix = new LinkedHashMap<>(sixth.values);
            versionSix.keySet().retainAll(sixth.data.idsAt(6));
            PhoneStore.preferences(c).edit().putString("settings", new JSONObject()
                    .put("version", 6).put("values", new JSONObject(versionSix)).toString()).commit();
            PhoneStore seventh = PhoneStore.read(c);
            PhoneUiCheck.check(seventh.values.entrySet().containsAll(versionSix.entrySet())
                            && seventh.value("reminders.alarm-mode").equals("false"),
                    "v6 upgrade must preserve all settings without opting into alarm audio");
            seventh.changed(Collections.singletonMap("reminders.alarm-mode","true")).save(c);
            PhoneUiCheck.check(PhoneStore.read(c).value("reminders.alarm-mode").equals("true"),
                    "Alarm audio opt-in did not persist");
            Map<String, String> dayEdits = new LinkedHashMap<>();
            dayEdits.put("call.fajr.mode", "adhan");dayEdits.put("call.fajr.enabled", "true");
            dayEdits.put("call.fajr.weekdays", "127");dayEdits.put("quiet.enabled", "false");
            dayEdits.put("call.fajr.day-0-sound", "silent");dayEdits.put("call.fajr.day-0-vibrate", "true");
            dayEdits.put("call.fajr.length-percent", "75");dayEdits.put("call.fajr.default-audio", "false");
            PhoneStore perDay = fourth.changed(dayEdits);
            Calendar sundayDate = new GregorianCalendar(perDay.zone());
            sundayDate.clear();sundayDate.set(2026, 10, 22, 0, 4);
            long prayerAt = sundayDate.getTimeInMillis();
            ReminderEvent onSunday = new ReminderEvent("fixture", "call", 0, prayerAt, prayerAt);
            ReminderEvent beforeSunday = new ReminderEvent("fixture-before", "before", 0, prayerAt - 300000, prayerAt);
            PhoneUiCheck.check(perDay.eventMode(onSunday) == 4 && perDay.eventVibrate(onSunday)
                    && perDay.effectiveMode(0, 1) == 2 && !perDay.vibrateOnDay(0, 1)
                    && perDay.audioPercent(0) == 75 && perDay.audioDuration(0) == 0,
                    "Day sound/vibration or per-prayer percent leaked into defaults");
            PhoneStore disabled = perDay.changed(Collections.singletonMap("call.fajr.enabled", "false"));
            PhoneUiCheck.check(disabled.eventMode(onSunday) == 0 && !disabled.eventVibrate(onSunday),
                    "Day override re-enabled a disabled prayer");
            dayEdits.clear();dayEdits.put("call.fajr.day-0-sound", "adhan");
            dayEdits.put("quiet.enabled", "true");dayEdits.put("quiet.start", "0");
            dayEdits.put("quiet.end", "60");dayEdits.put("quiet.mode", "silent");
            PhoneStore boundary = perDay.changed(dayEdits);
            PhoneUiCheck.check(boundary.eventMode(beforeSunday) == 2 && boundary.eventMode(onSunday) == 4
                    && !boundary.eventVibrate(onSunday),
                    "Legacy quiet hours stopped following actual event time at the date boundary");
            migrated.save(c);
            PhoneAudio.importFile(c, c.getAssets().open("adhan/almalki.mp3"), "reminders.voice", "Library default");
            PhoneStore imported = PhoneStore.read(c);
            String hash = imported.value("audio.custom.default");
            PhoneUiCheck.check(
                    imported.voice(0).equals("custom")
                            && PhoneAudio.file(c, imported, 0, true).isFile(),
                    "Imported global voice not inherited");
            PhoneAudio.importFile(c, c.getAssets().open("adhan/chebae_fajr.mp3"), "call.fajr.voice", "Library Fajr");
            PhoneStore perPrayer = PhoneStore.read(c);
            PhoneUiCheck.check(perPrayer.value("call.fajr.voice").equals("custom")
                            && perPrayer.value("audio.custom.default").equals(hash)
                            && !perPrayer.value("audio.custom.fajr").equals(hash)
                            && PhoneAudio.file(c, perPrayer, 0, false).isFile()
                            && perPrayer.value("call.dhuhr.voice").equals("inherit")
                            && perPrayer.voice(2).equals("custom"),
                    "A custom prayer recording replaced the default or another prayer's inheritance");
            String fajrHash = perPrayer.value("audio.custom.fajr");
            PhoneUiCheck.check(PhoneAudio.library(c).size() == 2
                            && PhoneAudio.name(c, perPrayer, "reminders.voice").equals("Library default")
                            && PhoneAudio.name(c, perPrayer, "call.fajr.voice").equals("Library Fajr"),
                    "Named imports did not retain two reusable library recordings");
            PhoneAudio.select(c, "call.dhuhr.voice", hash);
            PhoneStore reused = PhoneStore.read(c);
            PhoneUiCheck.check(reused.value("audio.custom.dhuhr").equals(hash)
                            && reused.value("call.dhuhr.voice").equals("custom")
                            && reused.value("audio.custom.fajr").equals(fajrHash),
                    "Selecting an existing recording did not preserve other prayer selections");
            PhoneAudio.select(c, "reminders.voice", fajrHash);
            PhoneAudio.select(c, "call.dhuhr.voice", fajrHash);
            PhoneAudio.cleanup(c);
            PhoneUiCheck.check(PhoneAudio.library(c).size() == 2 && PhoneAudio.file(c, hash).isFile(),
                    "Cleanup removed an unselected library recording");
            PhoneAudio.select(c, "reminders.voice", hash);
            File index = new File(directory, "custom-audio/library.json");
            byte[] validIndex = Files.readAllBytes(index.toPath());
            Files.write(index.toPath(), "{invalid".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            LanCheck.rejects(() -> PhoneAudio.cleanup(c));
            LanCheck.rejects(() -> PhoneAudio.importFile(c, c.getAssets().open("adhan/almalki.mp3"),
                    "reminders.voice", "Must not overwrite damaged index"));
            PhoneUiCheck.check(new String(Files.readAllBytes(index.toPath()), java.nio.charset.StandardCharsets.UTF_8)
                                    .equals("{invalid")
                            && PhoneAudio.file(c, hash).isFile() && PhoneAudio.file(c, fajrHash).isFile()
                            && PhoneStore.read(c).value("audio.custom.default").equals(hash),
                    "Damaged library lost its index, recording or previous selection");
            for (String malformed : new String[] {
                    "{\"version\":\"1\",\"entries\":{}}", "{\"version\":1.5,\"entries\":{}}",
                    "{\"version\":1,\"entries\":{\"" + hash + "\":123}}",
                    "{\"version\":1,\"entries\":{\"" + hash + "\":null}}",
                    "{\"version\":1,\"entries\":{}} trailing"}) {
                byte[] invalidIndex = malformed.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                Files.write(index.toPath(), invalidIndex);
                LanCheck.rejects(() -> PhoneAudio.cleanup(c));
                PhoneUiCheck.check(Arrays.equals(invalidIndex, Files.readAllBytes(index.toPath()))
                                && PhoneAudio.file(c, hash).isFile() && PhoneAudio.file(c, fajrHash).isFile(),
                        "Malformed audio metadata was coerced, overwritten or deleted recordings");
            }
            Files.write(index.toPath(), validIndex);
            Files.delete(index.toPath());
            PhoneUiCheck.check(PhoneAudio.library(c).size() == 2
                            && PhoneStore.read(c).value("audio.custom.default").equals(hash)
                            && PhoneStore.read(c).value("audio.custom.fajr").equals(fajrHash),
                    "Legacy slot recordings were not adopted without changing selections");
            LanCheck.rejects(() -> PhoneAudio.select(c, "reminders.voice", "../outside"));
            LanCheck.rejects(() -> PhoneAudio.importFile(c, c.getAssets().open("adhan/almalki.mp3"),
                    "reminders.voice", " "));
            PhoneUiCheck.check(PhoneAudio.library(c).size() == 2
                            && PhoneStore.read(c).value("audio.custom.default").equals(hash),
                    "Invalid library selection or name changed previous audio");
            Context failedSelection = new ContextWrapper(c) {
                @Override public Context createDeviceProtectedStorageContext() { return this; }
                @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                    SharedPreferences delegate = c.getSharedPreferences(name, mode);
                    return (SharedPreferences) java.lang.reflect.Proxy.newProxyInstance(
                            SharedPreferences.class.getClassLoader(), new Class<?>[] {SharedPreferences.class},
                            (proxy, method, arguments) -> {
                                if (!method.getName().equals("edit")) return method.invoke(delegate, arguments);
                                return java.lang.reflect.Proxy.newProxyInstance(
                                        SharedPreferences.Editor.class.getClassLoader(),
                                        new Class<?>[] {SharedPreferences.Editor.class},
                                        (editor, operation, values) -> operation.getName().equals("commit") ? false
                                                : operation.getReturnType().equals(Void.TYPE) ? null : editor);
                            });
                }
            };
            LanCheck.rejects(() -> PhoneAudio.importFile(failedSelection,
                    c.getAssets().open("adhan/almalki.mp3"), "call.asr.voice", "Durable library name"));
            PhoneUiCheck.check(PhoneStore.read(c).value("audio.custom.default").equals(hash)
                            && PhoneStore.read(c).value("call.asr.voice").equals("inherit")
                            && PhoneAudio.name(c, PhoneStore.read(c), "reminders.voice").equals("Durable library name")
                            && PhoneAudio.library(c).size() == 2,
                    "Failed selection changed settings or lost the durably named library entry");
            LanCheck.rejects(() ->
                    PhoneAudio.importFile(
                            c, new ByteArrayInputStream(new byte[] {1, 2, 3}), "reminders.voice"));
            PhoneUiCheck.check(
                    PhoneStore.read(c).value("audio.custom.default").equals(hash),
                    "Invalid audio lost previous selection");
            LanCheck.rejects(() ->
                    PhoneAudio.importFile(
                            c,
                            new InputStream() {
                                @Override
                                public int read() throws IOException {
                                    throw new IOException("Interrupted fixture copy");
                                }
                            },
                            "reminders.voice"));
            PhoneUiCheck.check(
                    PhoneStore.read(c).value("audio.custom.default").equals(hash),
                    "Failed copy lost previous audio");
            LanCheck.rejects(() ->
                    PhoneAudio.importFile(
                            c,
                            new InputStream() {
                                long remaining = PhoneAudio.MAX_BYTES + 1;

                                @Override
                                public int read() {
                                    return remaining-- > 0 ? 0 : -1;
                                }

                                @Override
                                public int read(byte[] bytes, int offset, int length) {
                                    if (remaining <= 0) return -1;
                                    int n = (int) Math.min(length, remaining);
                                    Arrays.fill(bytes, offset, offset + n, (byte) 0);
                                    remaining -= n;
                                    return n;
                                }
                            },
                            "reminders.voice"));
            PhoneUiCheck.check(
                    PhoneStore.read(c).value("audio.custom.default").equals(hash),
                    "Oversized import lost previous audio");
            PhoneAlarms.channels(c);
            NotificationManager manager = c.getSystemService(NotificationManager.class);
            PhoneUiCheck.check(
                    manager.getNotificationChannel(PhoneAlarms.SILENT).getSound() == null
                            && !manager.getNotificationChannel(PhoneAlarms.SILENT).shouldVibrate(),
                    "Silent channel produces output");
            PhoneUiCheck.check(
                    manager.getNotificationChannel(PhoneAlarms.VIBRATION).getSound() == null
                            && manager.getNotificationChannel(PhoneAlarms.VIBRATION)
                                    .shouldVibrate(),
                    "Vibration channel has sound or no vibration");
        } finally {
            PhoneStore.preferences(c).edit().clear().commit();
            base.deleteSharedPreferences(key + "phone-prayer");
            File audio = new File(directory, "custom-audio");
            File[] files = audio.listFiles();
            if (files != null) for (File file : files) Files.delete(file.toPath());
            Files.deleteIfExists(audio.toPath());
            Files.delete(directory.toPath());
        }
    }

    private static void checkRetiredChoice(Context c) throws Exception {
        Catalog catalog = new Catalog(c);
        catalog.data.put("themes", new JSONObject().put("fixture-theme", new JSONObject().put("colors", new JSONObject())));
        JSONObject earlierChoice = new JSONObject("""
                {"version":18,"id":"fixture.choice","from":"original","to":"retired"}
                """);
        JSONObject retiredChoice = new JSONObject("""
                {"version":19,"id":"fixture.choice","from":"retired","to":"replacement"}
                """);
        JSONObject retiredVoice = new JSONObject("""
                {"version":19,"id":"reminders.voice","from":"almalki","to":"alarkani"}
                """);
        PhoneData before = choiceMigrationFixture(catalog, 18, "retired", "almalki", earlierChoice);
        Map<String, String> saved = new LinkedHashMap<>(before.defaults);
        saved.keySet().retainAll(before.idsAt(17));
        saved.put("fixture.choice", "original");
        saved.put("reminders.voice", "alafasy");
        saved.put("call.fajr.voice", "alafasy");
        saved.put("reminders.volume", "35");
        String record = new JSONObject().put("version", 17).put("values", new JSONObject(saved)).toString();
        PhoneStore previous = PhoneStore.parse(before, record);
        PhoneUiCheck.check(previous.value("fixture.choice").equals("retired")
                        && previous.value("reminders.voice").equals("almalki")
                        && previous.value("call.fajr.voice").equals("chebae_fajr"),
                "Pre-retirement fixture did not load the earlier migration and legacy voices");

        PhoneData withoutChoice = choiceMigrationFixture(catalog, 19, "replacement", "alarkani", earlierChoice, retiredVoice);
        LanCheck.rejects(() -> PhoneStore.parse(withoutChoice, record));
        PhoneData withoutVoice = choiceMigrationFixture(catalog, 19, "replacement", "alarkani", earlierChoice, retiredChoice);
        LanCheck.rejects(() -> PhoneStore.parse(withoutVoice, record));
        PhoneData target = choiceMigrationFixture(catalog, 19, "replacement", "alarkani",
                earlierChoice, retiredChoice, retiredVoice);
        Map<String, String> expected = new LinkedHashMap<>(saved);
        expected.put("fixture.choice", "replacement");
        expected.put("reminders.voice", "alarkani");
        expected.put("call.fajr.voice", "chebae_fajr");
        expected.put(PhoneTheme.STORAGE, "");
        PhoneUiCheck.check(PhoneStore.parse(target, record).values.equals(expected),
                "Retired Android choice migration changed other values or lost the legacy palette default");
    }

    private static PhoneData choiceMigrationFixture(Catalog catalog, int version, String option, String voice,
                                                    JSONObject... history) throws Exception {
        JSONObject source = new JSONObject("""
                {
                  "cities":[{"id":"fixture-city","lat":0,"lng":0,"method":"EGYPTIAN"}],
                  "stations":[],
                  "themeGlassOpacity":0.5,
                  "contract":{
                    "defaultCity":"fixture-city",
                    "defaultFajrVoice":"chebae_fajr",
                    "controls":[
                      {"id":"appearance.theme","kind":"choice","default":"fixture-theme","choices":["fixture-theme"]},
                      {"id":"prayer.method","kind":"choice","default":"city-default","choices":["city-default"]},
                      {"id":"prayer.sunrise-offset","kind":"number","default":"0","minimum":-30,"maximum":30},
                      {"id":"reminders.enabled","kind":"toggle","default":"false"},
                      {"id":"reminders.before","kind":"choice","default":"0","choices":["0"],"since":14},
                      {"id":"reminders.volume","kind":"number","default":"70","minimum":0,"maximum":100,"step":5},
                      {"id":"reminders.duration","kind":"number","default":"0","minimum":0,"maximum":600,"step":30}
                    ],
                    "perPrayer":[
                      {"suffix":"mode","kind":"choice","default":"off","choices":["off"]},
                      {"suffix":"voice","kind":"choice","default":"inherit","choices":"prayerVoices"},
                      {"suffix":"before","kind":"number","default":"0","minimum":0,"maximum":60},
                      {"suffix":"before-explicit","kind":"toggle","default":"false","since":14},
                      {"suffix":"after","kind":"number","default":"0","minimum":0,"maximum":60},
                      {"suffix":"offset","kind":"number","default":"0","minimum":-30,"maximum":30}
                    ]
                  }
                }
                """);
        source.getJSONObject("contract").put("version", version).getJSONArray("controls")
                .put(new JSONObject().put("id", "fixture.choice").put("kind", "choice").put("default", "kept")
                        .put("choices", new JSONArray(List.of("kept", option))))
                .put(new JSONObject().put("id", "reminders.voice").put("kind", "choice").put("default", voice)
                        .put("choices", "voices"));
        source.put("voices", new JSONArray().put(new JSONObject().put("id", voice))
                .put(new JSONObject().put("id", "chebae_fajr")));
        return new PhoneData(catalog, source.put("choiceMigrations", new JSONArray(Arrays.asList(history))));
    }

    private static void checkSpokenChannels(Context c, PhoneStore settings) throws Exception {
        Map<String, String> changes = new LinkedHashMap<>(Map.of(
                "call.dhuhr.enabled", "true", "call.dhuhr.weekdays", "32", "call.dhuhr.mode", "adhan",
                "call.dhuhr.after", "0", "call.dhuhr.day-5-sound", "inherit", "reminders.volume", "70",
                "call.dhuhr.default-audio", "true", "quiet.enabled", "false", "reminders.spoken", "true",
                "reminders.announce", "true"));
        changes.put("reminders.enabled", "true");
        changes.put("prayer.location-ready", "true");
        changes.put("prayer.adhan-dhuhr", "false");
        for (String prayer : new String[] {"fajr", "asr", "maghrib", "isha"})
            changes.put("call." + prayer + ".enabled", "false");
        PhoneAlarms.channels(c);
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        for (boolean vibrate : new boolean[] {false, true}) {
            changes.put("call.dhuhr.vibrate", Boolean.toString(vibrate));
            PhoneStore friday = settings.changed(changes);
            String suffix = vibrate ? "-vibrate" : "";
            var before = new PhoneAlarms.NoticeChannel(
                    vibrate ? PhoneAlarms.REMINDERS_VIBRATION : PhoneAlarms.REMINDERS, "before_jumuah", 2);
            var now = new PhoneAlarms.NoticeChannel(
                    vibrate ? PhoneAlarms.ALERTS_VIBRATION : PhoneAlarms.ALERTS, "now_jumuah", 2);
            PhoneUiCheck.check(PhoneAlarms.requiredNotices(friday).equals(Set.of(before, now)),
                    "Friday did not select just the Jumuah reminder and announcement");

            String beforeId = "phone-spoken-before_jumuah" + suffix, nowId = "phone-spoken-now_jumuah" + suffix;
            NotificationChannel previousBefore = manager.getNotificationChannel(beforeId);
            NotificationChannel previousNow = manager.getNotificationChannel(nowId);
            String state = PhoneAlarms.status(c, friday);
            PhoneUiCheck.check(state.equals(PhoneAlarms.status(c, friday))
                            && Objects.equals(previousBefore, manager.getNotificationChannel(beforeId))
                            && Objects.equals(previousNow, manager.getNotificationChannel(nowId)),
                    "Reading the alert status changed spoken channels");
            if (previousBefore == null || previousNow == null)
                PhoneUiCheck.check(state.equals("phone_permission_missing"), "Missing spoken channel reported ready");

            PhoneAlarms.provisionSpokenChannels(c, friday);
            checkSpokenChannel(c, manager, beforeId, previousBefore, before.base());
            checkSpokenChannel(c, manager, nowId, previousNow, now.base());
            if (PhoneAlarms.notifications(c))
                PhoneUiCheck.check(PhoneAlarms.status(c, friday).equals(PhoneAlarms.exact(c)
                        ? "phone_alerts_ready" : "phone_alerts_approximate"), "Provisioned Friday alerts reported unavailable");

            NotificationChannel silentBase = new NotificationChannel(before.base(), "Test", NotificationManager.IMPORTANCE_HIGH);
            silentBase.setSound(null, null);
            NotificationChannel blockedBase = new NotificationChannel(now.base(), "Test", NotificationManager.IMPORTANCE_NONE);
            blockedBase.setSound(manager.getNotificationChannel(now.base()).getSound(), null);
            PhoneUiCheck.check(before.select(Map.of(before.base(), silentBase)).equals(before.base())
                            && now.select(Map.of(now.base(), blockedBase)).equals(now.base()),
                    "A spoken notice bypassed a silent or blocked base channel");
        }
        NotificationChannel base = new NotificationChannel("test-base", "Test", NotificationManager.IMPORTANCE_HIGH);
        NotificationChannel spoken = new NotificationChannel("test-spoken", "Test", NotificationManager.IMPORTANCE_HIGH);
        base.setVibrationPattern(new long[] {0, 80, 160, 240});
        for (boolean vibrate : new boolean[] {true, false}) {
            base.enableVibration(vibrate);
            PhoneAlarms.inheritVibration(spoken, base);
            PhoneUiCheck.check(spoken.shouldVibrate() == vibrate
                            && Arrays.equals(spoken.getVibrationPattern(), base.getVibrationPattern()),
                    "New spoken channel did not inherit the base vibration setting and pattern");
        }
    }

    private static void checkSpokenChannel(Context c, NotificationManager manager, String id,
            NotificationChannel previous, String baseId) throws Exception {
        NotificationChannel spoken = manager.getNotificationChannel(id);
        PhoneUiCheck.check(spoken != null, "Friday spoken channel was not provisioned");
        if (previous != null) {
            PhoneUiCheck.check(previous.equals(spoken), "Provisioning changed an existing spoken channel");
        } else {
            NotificationChannel base = manager.getNotificationChannel(baseId);
            PhoneUiCheck.check(spoken.shouldVibrate() == base.shouldVibrate()
                            && Arrays.equals(spoken.getVibrationPattern(), base.getVibrationPattern()),
                    "New Friday spoken channel changed effective base vibration");
        }
        try (var source = c.getContentResolver().openAssetFileDescriptor(spoken.getSound(), "r")) {
            PhoneUiCheck.check(source != null && source.getLength() > 0, "Spoken channel references missing media");
        }
    }
}
