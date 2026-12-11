package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import tv.miqat.core.AppearanceLighting
import tv.miqat.core.PrayerRules
import tv.miqat.core.ReminderRules
import tv.miqat.core.UiContract

class AndroidPhoneChoiceMigrationsTest {
    private fun readerValues(saved: IntProgression, min: Int, max: Int, step: Int, initial: Int): List<Int> {
        val firstStep = (min.toLong() + step).coerceAtMost(max.toLong()).toInt()
        return (saved + listOf(min, firstStep, max, initial)).distinct()
    }

    @Test fun schema18SharedPhoneNumbersStillFitTheirEditors() {
        val historical = mapOf(
            "prayer.hijri" to -2..2, "display.size" to (80..150 step 10), "reminders.volume" to (0..100 step 5),
            "appearance.lighting" to 0..100, "appearance.mihrab-opacity" to (50..100 step 5),
        ) + listOf("fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha").associate { "offsets.$it" to -30..30 }
        for ((id, saved) in historical) {
            val min = UiContract.minimum(id)
            val max = UiContract.maximum(id)
            val step = UiContract.numberStep(id)
            val initial = requireNotNull(System.getProperty("miqat.test.shared.$id")) { "Missing phone default: $id" }.toInt()
            fun offered(value: Int) = value in min..max && (value.toLong() - min) % step == 0L
            assertTrue(step > 0 && offered(initial) && saved.all(::offered), "$id lost a saved number or its phone default")
            val spec = SettingSpec(id, "number", "", emptyList(), min, max, step)
            for (value in readerValues(saved, min, max, step, initial)) {
                spec.validate(value.toString())
                when {
                    id.startsWith("offsets.") -> PrayerRules.validateOffsets(IntArray(6) { value })
                    id == "reminders.volume" -> PhonePrayerRules.validate(0.0, 0.0, IntArray(6), IntArray(6), IntArray(6), value, 0)
                    id == "appearance.lighting" -> assertEquals(value, AppearanceLighting.resolve(value, initial))
                    id == "appearance.mihrab-opacity" -> assertEquals(value, UiContract.mihrabOpacity(value.toDouble()))
                }
            }
        }
    }

    @Test fun schema18PhoneNumbersStillFitTheirEditorsAndReaders() {
        val duration = 0..600 step 30
        val volume = 0..100 step 5
        val length = 5..100 step 5
        val clock = 0..1439
        val historical = mapOf(
            "reminders.duration" to duration, "perPrayer.duration" to duration,
            "perPrayer.volume" to volume, "reminders.length-percent" to length, "perPrayer.length-percent" to length,
            "fasting.eve-time" to clock, "quiet.start" to clock, "quiet.end" to clock,
            "fasting.suhoor-minutes" to (5..120 step 5), "perPrayer.weekdays" to 0..127,
            "perPrayer.before" to 0..60, "perPrayer.after" to 0..60,
        )
        val silent = IntArray(6)
        for ((id, oldValues) in historical) {
            val specification = requireNotNull(System.getProperty("miqat.test.$id")) { "Missing phone setting: $id" }
            val (min, max, step, initial) = specification.split(",").map(String::toInt)
            fun offered(value: Int) = value in min..max && (value.toLong() - min) % step == 0L
            assertTrue(step > 0 && offered(initial) && offered(max), "$id invalid bounds or default")
            assertTrue(oldValues.all(::offered), "$id lost values saved by schema 18")
            for (value in readerValues(oldValues, min, max, step, initial)) {
                when (id) {
                    "reminders.duration" -> PhonePrayerRules.validate(0.0, 0.0, silent, silent, silent, 0, value)
                    "perPrayer.duration" -> PhonePrayerRules.cutoffMillis(1000, 100, value)
                    "perPrayer.volume" -> PhonePrayerRules.validate(0.0, 0.0, silent, silent, silent, value, 0)
                    "reminders.length-percent", "perPrayer.length-percent" -> PhonePrayerRules.cutoffMillis(1000, value, 0)
                    "perPrayer.before", "perPrayer.after" -> {
                        val minutes = intArrayOf(value, 0, 0, 0, 0, 0)
                        PhonePrayerRules.validate(0.0, 0.0, silent, minutes, minutes, 0, 0)
                    }
                    "fasting.suhoor-minutes" -> FastingPreferences(false, false, false, false, false, value, false)
                    "fasting.eve-time" -> FastingPreferences(false, false, false, false, false, 0, false, value)
                    "quiet.start", "quiet.end" ->
                        ReminderRules.alertMode(1.0, 0.0, 127.0, 0.0, true, value.toDouble(), value.toDouble(), 4.0)
                    "perPrayer.weekdays" ->
                        ReminderRules.alertMode(1.0, 0.0, value.toDouble(), 0.0, false, 0.0, 0.0, 4.0)
                }
            }
        }
    }

    @Test fun androidSavedChoicesUpgradeOncePerVersionAndOnlyForSavedKeys() {
        val mode = "fixture.choice"
        val unrelated = "call.dhuhr.mode"
        val saved = mapOf(mode to "old", unrelated to "old")
        val migrations = listOf(
            AndroidPhoneChoiceMigration(17, mode, "old", "middle"),
            AndroidPhoneChoiceMigration(17, mode, "middle", "early"),
            AndroidPhoneChoiceMigration(17, "call.isha.mode", "old", "adhan"),
            AndroidPhoneChoiceMigration(18, mode, "middle", "adhan"),
        )
        fun apply(version: Int, values: Map<String, String> = saved) =
            AndroidPhoneChoiceMigrations.apply(version, 18, values, migrations)
        assertEquals(mapOf(mode to "adhan", unrelated to "old"), apply(16))
        assertEquals(mapOf(mode to "early", unrelated to "old"), apply(16, saved + (mode to "middle")))
        assertEquals(mapOf(mode to "adhan", unrelated to "old"), apply(17, saved + (mode to "middle")))
        assertEquals(saved, apply(17))
        assertEquals(saved, apply(18))
        assertEquals("old", saved[mode])
    }

    @Test fun androidChoiceMigrationUsesSupportedPrayerAndQuietModes() {
        val prayer = "call.fajr.mode"
        val quiet = "quiet.mode"
        val values = mapOf(prayer to "off", quiet to "vibration")
        for ((id, unsupported) in listOf(prayer to "inherit", quiet to "notification")) {
            val migration = AndroidPhoneChoiceMigration(18, id, values.getValue(id), unsupported)
            assertFailsWith<IllegalArgumentException> {
                AndroidPhoneChoiceMigrations.apply(17, 18, values, listOf(migration))
            }
            val expected = values + if (id == prayer) mapOf(id to "silent", "call.fajr.enabled" to "false")
                else mapOf(id to "silent")
            assertEquals(expected, AndroidPhoneChoiceMigrations.apply(
                17, 18, values, listOf(migration.copy(to = "silent")),
            ))
        }
        assertEquals(4, PhonePrayerRules.prayerMode("silent"))
        assertEquals(-1, PhonePrayerRules.prayerMode("inherit"))
    }

    @Test fun androidQuietModeMigrationCannotRetireAlertSuppression() {
        val id = "quiet.mode"
        val off = AndroidPhoneChoiceMigration(20, id, "off", "silent")
        assertFailsWith<IllegalArgumentException> {
            AndroidPhoneChoiceMigrations.apply(18, 20, mapOf(id to "off"), listOf(off))
        }
        val vibration = AndroidPhoneChoiceMigration(19, id, "vibration", "off")
        assertFailsWith<IllegalArgumentException> {
            AndroidPhoneChoiceMigrations.apply(18, 20, mapOf(id to "vibration"), listOf(vibration, off))
        }
    }

    @Test fun androidPrayerModeRetirementKeepsAnEffectiveOptOut() {
        val mode = "call.fajr.mode"
        val enabled = "call.fajr.enabled"
        val otherPrayer = "call.dhuhr.enabled"
        val saved = mapOf(mode to "off", enabled to "true", otherPrayer to "true", "reminders.enabled" to "true")
        val rules = listOf(AndroidPhoneChoiceMigration(19, mode, "off", "silent"))
        val updated = AndroidPhoneChoiceMigrations.apply(18, 19, saved, rules)
        assertEquals(saved + mapOf(mode to "silent", enabled to "false"), updated)
        assertEquals(updated, AndroidPhoneChoiceMigrations.apply(19, 19, updated, rules))
        val active = saved + (mode to "adhan")
        assertEquals(active, AndroidPhoneChoiceMigrations.apply(18, 19, active, rules))
    }

    @Test fun androidPrayerModeRetirementKeepsAnOptOutAcrossSkippedVersions() {
        val mode = "call.fajr.mode"
        val enabled = "call.fajr.enabled"
        val saved = mapOf(mode to "vibration", enabled to "true", "reminders.enabled" to "true",
            "call.dhuhr.enabled" to "true")
        val stop = AndroidPhoneChoiceMigration(19, mode, "vibration", "off")
        val replacement = AndroidPhoneChoiceMigration(20, mode, "off", "silent")
        val migrations = listOf(stop, replacement)
        val intermediate = AndroidPhoneChoiceMigrations.apply(18, 19, saved, listOf(stop))
        assertEquals(saved + (mode to "off"), intermediate)
        val expected = saved + mapOf(mode to "silent", enabled to "false")
        assertEquals(expected, AndroidPhoneChoiceMigrations.apply(19, 20, intermediate, migrations))
        assertEquals(expected, AndroidPhoneChoiceMigrations.apply(18, 20, saved, migrations))
    }

    @Test fun androidChoiceMigrationUsesTheDefaultFromAnIntroducedField() {
        val close = "reminders.close"
        val saved = mapOf("reminders.enabled" to "true")
        val initialClose = AndroidPhoneChoiceDefault(16, close, "0")
        val rule = AndroidPhoneChoiceMigration(19, close, "0", "1")
        val intermediate = AndroidPhoneChoiceMigrations.apply(15, 18, saved, emptyList(),
            introductions = listOf(initialClose))
        assertEquals(saved + (close to "0"), intermediate)
        val expected = saved + (close to "1")
        assertEquals(expected, AndroidPhoneChoiceMigrations.apply(15, 19, saved, listOf(rule),
            introductions = listOf(initialClose)))
        assertEquals(expected, AndroidPhoneChoiceMigrations.apply(18, 19, intermediate, listOf(rule),
            introductions = listOf(initialClose)))
        val explicit = saved + (close to "5")
        assertEquals(explicit, AndroidPhoneChoiceMigrations.apply(18, 19, explicit, listOf(rule),
            introductions = listOf(initialClose)))
    }

    @Test fun androidWeekdayChoiceRetirementKeepsOnlyThatDayOff() {
        val sunday = "call.fajr.day-0-sound"
        val friday = "call.fajr.day-5-sound"
        val weekdays = "call.fajr.weekdays"
        val saved = mapOf(sunday to "vibration", friday to "off", weekdays to "127",
            "call.fajr.enabled" to "true", "call.dhuhr.weekdays" to "127")
        val stop = AndroidPhoneChoiceMigration(19, sunday, "vibration", "off")
        val sound = AndroidPhoneChoiceMigration(20, sunday, "off", "silent")
        val otherDay = AndroidPhoneChoiceMigration(20, friday, "off", "inherit")
        val migrations = listOf(stop, sound, otherDay)
        val intermediate = AndroidPhoneChoiceMigrations.apply(18, 19, saved, listOf(stop))
        assertEquals(saved + (sunday to "off"), intermediate)
        val expected = saved + mapOf(sunday to "silent", friday to "inherit", weekdays to "94")
        assertEquals(expected, AndroidPhoneChoiceMigrations.apply(19, 20, intermediate, migrations))
        assertEquals(expected, AndroidPhoneChoiceMigrations.apply(18, 20, saved, migrations))
    }

    @Test fun androidPresetBackgroundMigratesAtTheVersionThatChangesIt() {
        val preset = "appearance.preset"
        val theme = "appearance.theme"
        val background = "appearance.background"
        val saved = mapOf(preset to "ember", theme to "ember", background to "dunes")
        val retire = AndroidPhoneChoiceMigration(19, background, "dunes", "plain")
        val replacePreset = AndroidPhoneChoiceMigration(20, preset, "ember", "mihrab")
        val replaceTheme = AndroidPhoneChoiceMigration(20, theme, "ember", "mihrab")
        val replacePlain = AndroidPhoneChoiceMigration(20, background, "plain", "halo")
        val rules = listOf(retire, replacePreset, replaceTheme, replacePlain)
        val recipes = mapOf(19 to mapOf("ember" to "dunes"), 20 to mapOf("mihrab" to "halo"))
        val step = AndroidPhoneChoiceMigrations.apply(18, 19, saved, listOf(retire), recipes)
        assertEquals(saved + (background to "theme"), step)
        val withoutMatchingRecipe = AndroidPhoneChoiceMigrations.apply(18, 19, saved, listOf(retire),
            mapOf(19 to mapOf("mihrab" to "dunes")))
        assertEquals(saved + (background to "plain"), withoutMatchingRecipe)
        val expected = mapOf(preset to "mihrab", theme to "mihrab", background to "theme")
        assertEquals(expected, AndroidPhoneChoiceMigrations.apply(19, 20, step, rules, recipes))
        assertEquals(expected, AndroidPhoneChoiceMigrations.apply(18, 20, saved, rules, recipes))

        val simultaneous = listOf(retire.copy(version = 20), replacePreset, replaceTheme)
        val replacement = expected + (background to "plain")
        assertEquals(replacement, AndroidPhoneChoiceMigrations.apply(18, 20, saved, simultaneous, recipes))
        assertEquals(replacement, AndroidPhoneChoiceMigrations.apply(18, 20, saved, simultaneous.reversed(), recipes))
        val presetFirst = listOf(replacePreset.copy(version = 19), replaceTheme.copy(version = 19), retire.copy(version = 20))
        assertEquals(replacement, AndroidPhoneChoiceMigrations.apply(18, 20, saved, presetFirst, recipes))

        val retainedTheme = saved + (preset to "mihrab")
        val retainedArtwork = retainedTheme + (background to "theme")
        val retainedRecipes = mapOf(20 to mapOf("ember" to "dunes"))
        val replaceBackground = retire.copy(version = 20)
        for (ordered in listOf(listOf(replacePreset, replaceBackground), listOf(replaceBackground, replacePreset))) {
            assertEquals(retainedArtwork, AndroidPhoneChoiceMigrations.apply(18, 20, saved, ordered, retainedRecipes))
        }
        val presetRetiredFirst = listOf(replacePreset.copy(version = 19), replaceBackground)
        assertEquals(retainedArtwork, AndroidPhoneChoiceMigrations.apply(18, 20, saved, presetRetiredFirst, retainedRecipes))
        assertEquals(retainedArtwork, AndroidPhoneChoiceMigrations.apply(19, 20, retainedTheme, presetRetiredFirst, retainedRecipes))
        val themeRetiredToo = listOf(replacePreset, replaceTheme, replaceBackground)
        assertEquals(replacement, AndroidPhoneChoiceMigrations.apply(18, 20, saved, themeRetiredToo, retainedRecipes))
    }

    @Test fun androidSavedChoiceMigrationRejectsInvalidHistory() {
        val mode = "call.fajr.mode"
        val valid = AndroidPhoneChoiceMigration(17, mode, "old", "middle")
        val invalid = listOf(
            listOf(valid, AndroidPhoneChoiceMigration(17, mode, "old", "adhan")),
            listOf(valid, AndroidPhoneChoiceMigration(16, mode, "middle", "adhan")),
            listOf(AndroidPhoneChoiceMigration(19, mode, "old", "adhan")),
            listOf(AndroidPhoneChoiceMigration(1, mode, "old", "adhan")),
            listOf(AndroidPhoneChoiceMigration(17, "invalid", "old", "adhan")),
            listOf(AndroidPhoneChoiceMigration(17, mode, "old", "old")),
        )
        for (migrations in invalid) {
            assertFailsWith<IllegalArgumentException> {
                AndroidPhoneChoiceMigrations.apply(16, 18, mapOf(mode to "old"), migrations)
            }
        }
    }

    @Test fun androidChoiceMigrationRejectsDestinationsThatNeedOtherData() {
        val theme = "appearance.theme"
        val zone = "prayer.zone"
        val saved = mapOf(theme to "aurora", zone to "Europe/London")
        val custom = AndroidPhoneChoiceMigration(18, theme, "aurora", "custom")
        val system = AndroidPhoneChoiceMigration(18, zone, "Europe/London", "system")
        val builtIn = AndroidPhoneChoiceMigration(19, theme, "custom", "mihrab")
        assertFailsWith<IllegalArgumentException> {
            AndroidPhoneChoiceMigrations.apply(17, 19, saved, listOf(custom))
        }
        assertFailsWith<IllegalArgumentException> {
            AndroidPhoneChoiceMigrations.apply(17, 19, saved, listOf(system.copy(to = "Asia/Riyadh")))
        }
        assertEquals(saved + (theme to "mihrab"), AndroidPhoneChoiceMigrations.apply(
            17, 19, saved, listOf(custom, builtIn),
        ))
        assertEquals(saved + (zone to "system"), AndroidPhoneChoiceMigrations.apply(
            17, 19, saved, listOf(system),
        ))
        for (id in listOf("reminders.voice", "call.fajr.voice")) {
            val voice = AndroidPhoneChoiceMigration(18, id, "almalki", "custom")
            assertFailsWith<IllegalArgumentException> {
                AndroidPhoneChoiceMigrations.apply(17, 19, mapOf(id to "almalki"), listOf(voice))
            }
            val existing = mapOf(id to "custom")
            assertEquals(existing, AndroidPhoneChoiceMigrations.apply(17, 19, existing, listOf(voice)))
        }
    }

    @Test fun androidBackgroundMigrationsUsePhoneChoiceIds() {
        val id = "appearance.background"
        val saved = mapOf(id to "plain")
        val rule = AndroidPhoneChoiceMigration(18, id, "plain", "dunes")
        for (alias in listOf(rule.copy(from = "solid"), rule.copy(to = "solid"))) {
            assertFailsWith<IllegalArgumentException> {
                AndroidPhoneChoiceMigrations.apply(17, 18, saved, listOf(alias))
            }
        }
        assertEquals(mapOf(id to "dunes"), AndroidPhoneChoiceMigrations.apply(17, 18, saved, listOf(rule)))
    }

    @Test fun androidSavedChoicesMigrateTheNormalizedLegacyVoice() {
        val saved = mapOf(
            "reminders.voice" to "alafasy",
            "call.fajr.voice" to "alafasy",
            "call.dhuhr.voice" to "inherit",
        )
        val migrations = listOf(AndroidPhoneChoiceMigration(19, "reminders.voice", "almalki", "alarkani"))
        assertEquals(
            mapOf("reminders.voice" to "alarkani", "call.fajr.voice" to "chebae_fajr", "call.dhuhr.voice" to "inherit"),
            AndroidPhoneChoiceMigrations.apply(1, 19, saved, migrations),
        )
        assertEquals(
            mapOf("reminders.voice" to "almalki", "call.fajr.voice" to "chebae_fajr", "call.dhuhr.voice" to "inherit"),
            AndroidPhoneChoiceMigrations.apply(18, 18, saved, emptyList()),
        )
    }
}
