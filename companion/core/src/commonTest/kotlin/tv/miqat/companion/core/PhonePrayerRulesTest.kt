package tv.miqat.companion.core

import kotlin.test.*

class PhonePrayerRulesTest {
    @Test
    fun homeLayoutKeepsPrayerOrderAndAcceptsTheNextCivilDay() {
        val compact = PhoneHomeLayout("compact", "both")
        assertTrue(compact.showsCountdown)
        val tomorrow = times.map { it + 86_400_000 }.toDoubleArray()
        val afterIsha = PhonePrayerRules.selection(times, tomorrow, times.last())
        val isha = PhoneHomePrayer(5, times[5], false)
        val fajr = PhoneHomePrayer(0, tomorrow[0], true)
        assertEquals(listOf(isha, fajr), compact.prayerRows(afterIsha))
        assertEquals(listOf(PhoneHomePrayer(0, times[0], true)),
            compact.prayerRows(PhonePrayerRules.selection(times, tomorrow, 0.0)))
        val samePrayer = PhonePrayerSelection(times, 2, tv.miqat.core.PrayerSelection(2, 2, times[2]))
        assertEquals(listOf(2), compact.prayerRows(samePrayer)?.map { it.prayer })
        val hidden = PhoneHomeLayout("hidden", "none")
        assertFalse(hidden.showsCountdown)
        assertEquals(emptyList(), hidden.prayerRows(PhonePrayerRules.selection(null, null, 0.0)))
        val automatic = PhoneHomeLayout("mihrab", "all")
        assertEquals("compact", automatic.countdown)
        assertEquals("compact", PhoneHomeLayout(null, "all").countdown)
        assertEquals(times.mapIndexed { index, time -> PhoneHomePrayer(index, time, false) },
            automatic.prayerRows(afterIsha))
    }

    @Test
    fun filteredHomeShowsEveryKnownOccurrenceWhenAnAdjacentTimetableIsUnavailable() {
        val tomorrow = times.map { it + 86_400_000 }.toDoubleArray()
        val fajr = PhoneHomePrayer(0, tomorrow[0], true)
        val isha = PhoneHomePrayer(5, times.last(), false)
        fun rows(mode: String, today: DoubleArray?, following: DoubleArray?) =
            PhoneHomeLayout("hidden", mode).prayerRows(PhonePrayerRules.selection(today, following, times.last()))
        assertEquals(listOf(fajr), rows("next", null, tomorrow))
        assertEquals(listOf(fajr), rows("both", null, tomorrow))
        assertNull(rows("current", null, tomorrow))
        assertNull(rows("all", null, tomorrow))
        assertEquals(listOf(isha), rows("current", times, null))
        assertEquals(listOf(isha), rows("both", times, null))
        assertNull(rows("next", times, null))
        for (mode in listOf("all", "current", "next", "both")) assertNull(rows(mode, null, null))
        assertEquals(emptyList(), rows("none", null, null))
        val beforeSunrise = PhonePrayerRules.selection(times, tomorrow, times[1] - 1)
        val afterSunrise = PhonePrayerRules.selection(times, tomorrow, times[1])
        assertEquals(listOf(PhoneHomePrayer(0, times[0], false), PhoneHomePrayer(1, times[1], true)),
            PhoneHomeLayout("hidden", "both").prayerRows(beforeSunrise))
        assertEquals(emptyList(), PhoneHomeLayout("hidden", "current").prayerRows(afterSunrise))
        val all = PhoneHomeLayout("hidden", "all").prayerRows(afterSunrise)
        assertEquals(times.mapIndexed { index, time -> PhoneHomePrayer(index, time, index == 2) }, all)
    }

    @Test
    fun callScreenClosesWithPlaybackOrAtTheChosenDeadline() {
        val openedAt = 123_000L
        val automatic = PhonePrayerRules.callScreenDeadline(openedAt, 0)
        assertFalse(PhonePrayerRules.closeCallScreen(automatic, openedAt, true))
        assertTrue(PhonePrayerRules.closeCallScreen(automatic, openedAt, false))
        for (minutes in listOf(1, 5, 10)) {
            val fixed = PhonePrayerRules.callScreenDeadline(openedAt, minutes)
            assertEquals(openedAt + 60_000L * minutes, fixed)
            assertFalse(PhonePrayerRules.closeCallScreen(fixed, fixed - 1, false))
            assertTrue(PhonePrayerRules.closeCallScreen(fixed, fixed, true))
        }
    }

    private val modes = intArrayOf(2, 0, 1, 2, 2, 2)
    private val none = IntArray(6)
    private val times = doubleArrayOf(600000.0, 900000.0, 1200000.0, 1800000.0, 2400000.0, 3000000.0)

    @Test fun manualCoordinatesParseLocalizedDecimalsWithoutAcceptingPartialInput() {
        assertEquals(-30.25, PhonePrayerRules.parseCoordinate(" −٣٠٫٢٥ "))
        assertEquals(31.5, PhonePrayerRules.parseCoordinate("۳۱.۵"))
        assertEquals(0.5, PhonePrayerRules.parseCoordinate("+5e-1"))
        for (invalid in listOf("", "-", "30north", "3,000", "NaN", "30f", "1e999")) {
            assertNull(PhonePrayerRules.parseCoordinate(invalid), invalid)
        }
    }

    @Test fun noticeChannelsFollowModeVibrationAndKind() {
        assertEquals("phone-prayers", PhonePrayerRules.noticeChannel(1, vibrate = false, reminder = false))
        assertEquals("phone-prayers", PhonePrayerRules.noticeChannel(2, vibrate = false, reminder = false))
        assertEquals("phone-prayers-vibrate", PhonePrayerRules.noticeChannel(1, vibrate = true, reminder = false))
        assertEquals("phone-reminders", PhonePrayerRules.noticeChannel(2, vibrate = false, reminder = true))
        assertEquals("phone-reminders-vibrate", PhonePrayerRules.noticeChannel(1, vibrate = true, reminder = true))
        for (reminder in listOf(false, true)) {
            assertEquals("phone-vibration", PhonePrayerRules.noticeChannel(3, vibrate = false, reminder = reminder))
            assertEquals("phone-vibration", PhonePrayerRules.noticeChannel(4, vibrate = true, reminder = reminder))
            assertEquals("phone-silent", PhonePrayerRules.noticeChannel(4, vibrate = false, reminder = reminder))
        }
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.noticeChannel(0, vibrate = false, reminder = false) }
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.noticeChannel(5, vibrate = false, reminder = false) }
    }

    @Test fun volumeUsesTheStreamMaximumAndAvailableSteps() {
        assertEquals(11,PhonePrayerRules.volumeIndex(70,15))
        assertEquals(5,PhonePrayerRules.volumeIndex(70,7))
        assertEquals(0,PhonePrayerRules.volumeIndex(0,15))
        assertEquals(1,PhonePrayerRules.volumeIndex(5,7))
        assertEquals(Int.MAX_VALUE,PhonePrayerRules.volumeIndex(100,Int.MAX_VALUE))
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.volumeIndex(-1,15) }
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.volumeIndex(101,15) }
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.volumeIndex(70,0) }
    }

    @Test fun nextPrayerStopsAtSunriseAndUsesTomorrowWithoutInventingPolarTimes() {
        val tomorrow=times.map { it+86400000 }.toDoubleArray()
        assertEquals(1,PhonePrayerRules.nextPrayer(times,tomorrow,600000.0)!!.next)
        assertEquals(2,PhonePrayerRules.nextPrayer(times,tomorrow,900000.0)!!.next)
        assertEquals(tomorrow[0],PhonePrayerRules.nextPrayer(times,tomorrow,3000000.0)!!.nextTime)
        assertNull(PhonePrayerRules.nextPrayer(times,null,3000000.0))
        assertNull(PhonePrayerRules.nextPrayer(null,null,0.0))
        assertEquals(tomorrow[0],PhonePrayerRules.nextPrayer(null,tomorrow,0.0)!!.nextTime)
    }

    @Test fun remindersStayIndependentAndSunriseNeverAlerts() {
        val before = intArrayOf(5, 0, 0, 0, 0, 0)
        val event = PhonePrayerRules.nextEvent(arrayOf(times), 0.0, modes, before, none, emptyArray())!!
        assertEquals("before", event.kind); assertEquals(300000.0, event.time)
        val call = PhonePrayerRules.nextEvent(arrayOf(times), 0.0, modes, before, none, arrayOf(event.id))!!
        assertEquals("call", call.kind); assertEquals(0, call.prayer)
        modes[0] = 0
        assertEquals(2, PhonePrayerRules.nextEvent(arrayOf(times), 0.0, modes, before, none, emptyArray())!!.prayer)
    }

    @Test fun defaultLeadPreservesExplicitAndDisabledPrayers() {
        val rules = PhonePrayerRules
        val leads = intArrayOf(rules.beforeMinutes(7, true, 15), 0,
            rules.beforeMinutes(0, true, 15), rules.beforeMinutes(0, false, 15), 0, 0)
        assertContentEquals(intArrayOf(7, 0, 0, 15, 0, 0), leads)
        val days = arrayOf(times)
        val onlyFajr = intArrayOf(2, 0, 0, 0, 0, 0)
        val reminder = rules.nextEvent(days, 0.0, onlyFajr, leads, none, emptyArray())!!
        assertEquals(180000.0, reminder.time)
        val changedLead = leads.copyOf().also { it[0] = 5 }
        val call = rules.nextEvent(days, 0.0, onlyFajr, changedLead, none, arrayOf(reminder.id))!!
        assertEquals("call", call.kind)
        assertEquals(times[0], call.time)
    }

    @Test fun weekdayOverridePrefersTheExistingDefaultWhenOffered() {
        val choices = listOf("adhan", "notification", "silent")
        assertEquals("adhan", PhonePrayerRules.defaultWeekdaySound("adhan", choices))
        assertEquals("notification", PhonePrayerRules.defaultWeekdaySound("notification", choices))
        for (mode in listOf("off", "vibration", "silent"))
            assertEquals("silent", PhonePrayerRules.defaultWeekdaySound(mode, choices))
        val retired = listOf("inherit", "adhan", "off", "vibration")
        for (offered in listOf(retired, retired.reversed(), retired + "silent"))
            assertEquals("vibration", PhonePrayerRules.defaultWeekdaySound("vibration", offered))
    }

    @Test fun weekdayOverrideFallsBackToAnAvailableSound() {
        assertEquals("silent", PhonePrayerRules.defaultWeekdaySound("notification", listOf("vibration", "silent")))
        assertEquals("vibration", PhonePrayerRules.defaultWeekdaySound("notification", listOf("vibration", "off")))
        assertEquals("vibration", PhonePrayerRules.defaultWeekdaySound("notification", listOf("off", "vibration")))
        assertEquals("off", PhonePrayerRules.defaultWeekdaySound("adhan", listOf("off")))
        assertEquals("off", PhonePrayerRules.defaultWeekdaySound("silent", listOf("adhan", "off")))
        assertEquals("vibration", PhonePrayerRules.defaultWeekdaySound("silent", listOf("adhan", "vibration")))
    }

    @Test fun spokenNoticeReplacesOnlyAudibleNonAdhanSound() {
        val rules = PhonePrayerRules
        assertEquals(2, rules.callMode(2, adhan = true, prayerAdhan = true, audibleAdhan = true))
        assertEquals(1, rules.callMode(2, adhan = false, prayerAdhan = true, audibleAdhan = true))
        assertEquals(1, rules.callMode(2, adhan = true, prayerAdhan = false, audibleAdhan = true))
        assertEquals(4, rules.callMode(2, adhan = false, prayerAdhan = false, audibleAdhan = false))
        for (mode in listOf(0, 1, 3, 4))
            assertEquals(mode, rules.callMode(mode, adhan = false, prayerAdhan = false, audibleAdhan = true))
        assertEquals("before_jumuah", rules.announcementClip("before", 2, 2, true, true, true))
        assertEquals("now_dhuhr", rules.announcementClip("call", 1, 2, false, true, true))
        assertNull(rules.announcementClip("before", 2, 0, false, false, true))
        assertNull(rules.announcementClip("before", 3, 0, false, true, true))
        assertNull(rules.announcementClip("call", 2, 0, false, true, true))
        assertNull(rules.announcementClip("call", 1, 0, false, true, false))
        assertNull(rules.announcementClip("call", 4, 0, false, true, true))
        assertNull(rules.announcementClip("after", 1, 0, false, true, true))
        assertNull(rules.announcementClip("before", 1, 1, false, true, true))
    }

    @Test fun batchIncludesEveryFutureReminderWithoutReplayingOneAlreadyDue() {
        val before = intArrayOf(5, 0, 0, 0, 0, 0)
        val after = intArrayOf(10, 0, 0, 0, 0, 0)
        val events = PhonePrayerRules.futureDayEvents(times, times[0], modes, before, after)
        assertEquals(listOf("after", "call", "call", "call", "call"), events.map { it.kind })
        assertEquals(listOf(0, 2, 3, 4, 5), events.map { it.prayer })
        assertEquals(listOf(1200000.0, 1200000.0, 1800000.0, 2400000.0, 3000000.0), events.map { it.time })
    }

    @Test fun claimsAndLateWindowPreventReplaysButAllowOnTimeRecovery() {
        val call = PhonePrayerRules.nextEvent(arrayOf(times), 600001.0, modes, none, none, emptyArray())!!
        assertEquals(0, call.prayer)
        assertTrue(PhonePrayerRules.due(call.time, 719999.0)); assertFalse(PhonePrayerRules.due(call.time, 720000.0))
        assertFalse(PhonePrayerRules.due(call.time, 599999.0))
        assertEquals(2, PhonePrayerRules.nextEvent(arrayOf(times), 600001.0, modes, none, none, arrayOf(call.id))!!.prayer)
        assertEquals(2, PhonePrayerRules.nextEvent(arrayOf(times), 720000.0, modes, none, none, emptyArray())!!.prayer)
    }

    @Test fun simultaneousEventsRemainDeliverableAndDayOrderDoesNotChooseTheWrongTime() {
        val collapsed = times.copyOf(); collapsed[2] = collapsed[0]
        val first = PhonePrayerRules.nextEvent(arrayOf(times.map { it + 86400000 }.toDoubleArray(), collapsed), 600000.0, modes, none, none, emptyArray())!!
        val second = PhonePrayerRules.nextEvent(arrayOf(collapsed), 600001.0, modes, none, none, arrayOf(first.id))!!
        assertEquals(0, first.prayer); assertEquals(2, second.prayer)
    }

    @Test fun afterRemindersAndUnavailableAstronomyAreExplicit() {
        val after = intArrayOf(5, 0, 0, 0, 0, 0)
        val call = PhonePrayerRules.nextEvent(arrayOf(times), 0.0, modes, none, after, emptyArray())!!
        val event = PhonePrayerRules.nextEvent(arrayOf(times), 600000.0, modes, none, after, arrayOf(call.id))!!
        assertEquals("after", event.kind); assertEquals(900000.0, event.time)
        assertNull(PhonePrayerRules.nextEvent(emptyArray(), 0.0, modes, none, none, emptyArray()))
    }

    @Test fun malformedSettingsAndTimesAreRejected() {
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.validate(Double.NaN, 0.0, modes, none, none, 100, 0) }
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.validate(0.0, 181.0, modes, none, none, 100, 0) }
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.validate(0.0, 0.0, intArrayOf(2, 1, 1, 1, 1, 1), none, none, 100, 0) }
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.validate(0.0, 0.0, modes, intArrayOf(61, 0, 0, 0, 0, 0), none, 100, 0) }
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.validate(0.0, 0.0, modes, none, none, 101, 0) }
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.validate(0.0, 0.0, modes, none, none, 100, 31) }
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.nextEvent(arrayOf(doubleArrayOf(Double.NaN)), 0.0, modes, none, none, emptyArray()) }
    }
    @Test fun weekdayAdhanDoesNotUnmuteOtherModesOrDiscardAnInheritedCap() {
        fun resolved(mode: Int, volume: Int, length: Int): List<Int> {
            val audio = PhonePrayerRules.weekdayAudio(mode, 0, 80, 30, volume, length)
            return listOf(audio.volume, audio.percent, audio.duration)
        }
        for (mode in listOf(-1, 0, 1, 3, 4)) assertEquals(listOf(0, 80, 30), resolved(mode, 90, 100))
        assertEquals(listOf(65, 80, 30), resolved(2, 65, 0))
        assertEquals(listOf(0, 100, 0), resolved(2, -5, 100))
        assertEquals(listOf(0, 25, 0), resolved(2, 0, 25))
    }

    @Test fun weekdayOverrideCannotEnableDisabledPrayerAndCutoffFollowsRecordingLength() {
        assertEquals(0, PhonePrayerRules.effectiveMode(2, false, 2))
        assertEquals(0, PhonePrayerRules.effectiveMode(0, true, 2))
        assertEquals(4, PhonePrayerRules.effectiveMode(2, true, 4))
        assertEquals(2, PhonePrayerRules.effectiveMode(2, true, -1))
        assertEquals(150000, PhonePrayerRules.cutoffMillis(200000, 75, 0))
        assertEquals(75000, PhonePrayerRules.cutoffMillis(100000, 75, 0))
        assertEquals(30000, PhonePrayerRules.cutoffMillis(200000, 75, 30))
        assertEquals(200000, PhonePrayerRules.cutoffMillis(200000, 100, 0))
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.cutoffMillis(0, 100, 0) }
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.cutoffMillis(200000, 101, 0) }
        assertFailsWith<IllegalArgumentException> { PhonePrayerRules.cutoffMillis(200000, 74, 0) }
    }
}
