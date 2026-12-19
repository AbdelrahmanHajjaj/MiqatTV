import CoreLocation
import XCTest

final class FirstUseTests: XCTestCase {
    @MainActor
    func testManualCityWithLocationDenied() {
        let app = launch(fixture: true, comparisonCity: "london")
        tap(app.buttons["Get started"])
        XCTAssertTrue(app.staticTexts["Location access is off. Allow it in app settings or choose your city."]
            .waitForExistence(timeout: 10))
        cityDefault(in: app, label: "City default", select: true)
        tap(app.descendants(matching: .any)["miqat.location.city"].firstMatch)

        search("London", in: app)
        tap(app.buttons["London"])
        cityDefault(in: app, label: "City default", select: false)
        tap(app.buttons["miqat.location.confirm"])
        let continueSetup = app.buttons["Continue"]
        XCTAssertTrue(continueSetup.isEnabled)

        let alerts = scheduledAlerts(in: app)
        XCTAssertEqual(alerts.value as? String, "1")
        setSwitch(alerts, enabled: false)
        tap(app.buttons["Skip"])

        app.terminate()
        app.launch()
        tap(app.buttons["Finish setting up Miqat"])
        cityDefault(in: app, label: "City default", select: false)
        reveal(alerts, in: app)
        XCTAssertEqual(alerts.value as? String, "0")
        tap(continueSetup)
        finishSetup(in: app)

        let card = app.descendants(matching: .any)["phone.home.date-city"].firstMatch
        XCTAssertTrue(card.buttons["London"].waitForExistence(timeout: 10))
        XCTAssertTrue(card.descendants(matching: .any)["phone.home.countdown"].firstMatch.exists)
        XCTAssertEqual(app.descendants(matching: .any).matching(identifier: "phone.home.countdown").count, 1)
        reveal(app.buttons["miqat.prayer.0"], in: app)
        reveal(app.staticTexts["Sunrise"], in: app)
        for index in [2, 3, 4, 5] {
            reveal(app.buttons["miqat.prayer.\(index)"], in: app)
        }
        XCTAssertFalse(app.staticTexts["Prayer times unavailable for this location and date."].exists)

        tap(app.tabBars.buttons["Settings"])
        tap(app.buttons["Location & calculation"])
        checkPrayerComparison(in: app, arabic: false)
    }

    @MainActor
    private func checkPrayerComparison(in app: XCUIApplication, arabic: Bool) {
        let open = app.buttons["prayer.online"]
        reveal(open, in: app)
        tap(open)
        let compare = app.buttons["phone.online.compare"]
        let disclosure = app.staticTexts[arabic
            ? "يرسل التحقق عبر الإنترنت الإحداثيات المستخدمة لحساب هذه المواقيت إلى AlAdhan."
            : "Check online sends the coordinates used for these prayer times to AlAdhan."]
        let failure = app.staticTexts[arabic
            ? "تعذرت المقارنة عبر الإنترنت. حاول مرة أخرى لاحقًا."
            : "Online check unavailable. Try again later."]
        XCTAssertTrue(disclosure.waitForExistence(timeout: 10))
        XCTAssertFalse(failure.exists)
        tap(compare)
        XCTAssertTrue(failure.waitForExistence(timeout: 10))
        tap(compare)
        for index in 0..<6 {
            let prayer = app.descendants(matching: .any)["phone.online.prayer.\(index)"].firstMatch
            reveal(prayer, in: app)
            XCTAssertTrue(prayer.label.contains("AlAdhan"))
        }
        tap(app.navigationBars[arabic ? "مقارنة المواقيت عبر الإنترنت" : "Check online"].buttons.firstMatch)
        XCTAssertTrue(app.navigationBars[arabic ? "الموقع" : "Location"].waitForExistence(timeout: 10))
    }

    @MainActor
    func testAllowNotificationsDuringSetup() {
        checkNotificationChoice(allow: true)
    }

    @MainActor
    func testDenyNotificationsDuringSetup() {
        checkNotificationChoice(allow: false)
    }

    @MainActor
    func testDeferLocationInArabic() {
        let app = launch(language: "ar", region: "EG", fixture: true, manageApps: true, comparisonCity: "cairo")
        XCTAssertTrue(app.staticTexts["مرحبًا بك في ميقات"].waitForExistence(timeout: 10))
        tap(app.buttons["ابدأ الآن"])
        let deferLocation = app.buttons["الإعداد لاحقاً"]
        XCTAssertTrue(deferLocation.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["متابعة"].isEnabled)
        tap(deferLocation)
        checkBackgroundChoices(in: app, arabic: true)
        finishSetup(in: app, arabic: true)

        app.terminate()
        app.launch()
        let confirmLocation = app.buttons["تأكيد الموقع"]
        XCTAssertTrue(confirmLocation.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["أكمل إعداد ميقات"].exists)
        let prayer = app.tabBars.buttons["الصلاة"]
        let tvs = app.tabBars.buttons["التلفاز"]
        let settings = app.tabBars.buttons["الإعدادات"]
        XCTAssertTrue(prayer.exists && settings.exists)
        XCTAssertGreaterThan(prayer.frame.midX, settings.frame.midX)

        tap(tvs)
        let pair = app.buttons["إقران تلفاز"]
        let setupTV = app.buttons["إعداد تلفازي"]
        XCTAssertTrue(pair.isHittable && setupTV.isHittable)
        XCTAssertEqual(pair.frame.midY, setupTV.frame.midY, accuracy: 2)
        XCTAssertGreaterThan(pair.frame.midX, setupTV.frame.midX)
        checkUnverifiedManageTVApps(in: app, arabic: true)
        setSwitch(app.switches["تجربة أجهزة افتراضية"], enabled: true, arabic: true)
        tap(app.buttons["Android / Google TV"])
        tap(app.segmentedControls.buttons["التحكّم"])
        checkRemoteStops(in: app, arabic: true)
        tap(app.navigationBars["Android / Google TV"].buttons.firstMatch)

        tap(prayer)
        reveal(confirmLocation, in: app)
        tap(confirmLocation)
        let confirm = app.buttons["miqat.location.confirm"]
        XCTAssertTrue(confirm.waitForExistence(timeout: 10))

        tap(settings)
        tap(app.buttons["المظهر والعرض"])
        checkAppearanceHome(in: app, arabic: true)
        tap(settings)
        checkAppearanceRotation(in: app, arabic: true)
        checkHomeLayout(in: app, arabic: true)
        tap(app.navigationBars["المظهر والعرض"].buttons.firstMatch)
        tap(app.buttons["المظهر والعرض"])
        checkClockScreen(in: app, arabic: true)
        tap(app.navigationBars["المظهر والعرض"].buttons.firstMatch)
        checkDeviceHealth(in: app, arabic: true, located: false, alerts: false, permission: "لم يُطلب الإذن")
        tap(app.buttons["تنبيهات الصلاة"])
        let alerts = scheduledAlerts(in: app, arabic: true)
        XCTAssertEqual(alerts.value as? String, "0")
        let offsets = app.buttons["تعديل مواقيت الصلاة بالدقائق"]
        reveal(offsets, in: app)
        tap(offsets)
        checkResetOffsets(in: app, arabic: true)
        tap(app.navigationBars["تعديل مواقيت الصلاة بالدقائق"].buttons.firstMatch)
        XCTAssertEqual(alerts.value as? String, "0")
        checkAlertPresentation(app, arabic: true)
        checkCallScreenClose(app, arabic: true)
        checkTestPreviews(app, arabic: true, notificationsAllowed: false)
        tap(app.navigationBars["تنبيهات الصلاة"].buttons.firstMatch)
        tap(app.buttons["المظهر والعرض"])
        let clock = app.descendants(matching: .any)["display.clock"].firstMatch
        let clockSystem = clock.buttons["النظام"]
        reveal(clockSystem, in: app)
        tap(clockSystem)
        XCTAssertTrue(clockSystem.isSelected)
        let last = clock.buttons["٢٤"]
        if clock.elementType == .segmentedControl { XCTAssertGreaterThan(clockSystem.frame.midX, last.frame.midX) }
        else { XCTAssertLessThan(clockSystem.frame.midY, last.frame.midY) }
        tap(app.navigationBars["المظهر والعرض"].buttons.firstMatch)

        tap(prayer)
        reveal(confirmLocation, in: app)
        tap(confirmLocation)
        XCTAssertTrue(confirm.waitForExistence(timeout: 10), "Location opens again after the Home shortcut")

        cityDefault(in: app, label: "حسب المدينة", select: true)
        let custom = app.buttons["إحداثيات مخصّصة"]
        let latitude = app.textFields["خط العرض"]
        let longitude = app.textFields["خط الطول"]
        let apply = app.buttons["تطبيق"]
        tap(custom)
        replace(latitude, with: "٣٠٫٠٥٠١")
        replace(longitude, with: "٣١٫٢٤٠١")
        XCTAssertEqual(latitude.value as? String, "٣٠٫٠٥٠١")
        XCTAssertEqual(longitude.value as? String, "٣١٫٢٤٠١")
        XCTAssertTrue(apply.isEnabled)
        tap(apply)
        cityDefault(in: app, label: "حسب المدينة", select: false)
        tap(confirm)
        tap(custom)
        XCTAssertTrue(latitude.waitForExistence(timeout: 10))
        XCTAssertEqual(latitude.value as? String, "30.0501")
        XCTAssertEqual(longitude.value as? String, "31.2401")
        tap(app.navigationBars["إحداثيات مخصّصة"].buttons["إلغاء"])
        checkPrayerComparison(in: app, arabic: true)
        tap(app.navigationBars["الموقع"].buttons.firstMatch)
        checkRadioControls(app, arabic: true)
        tap(app.navigationBars.buttons["تم"])
        tap(settings)
        checkUnavailableClock(in: app, arabic: true)
    }

    @MainActor
    func testCustomCoordinatesAndTimeZone() {
        let app = launch()
        tap(app.buttons["Get started"])
        let custom = app.buttons["Custom coordinates"]
        let latitude = app.textFields["Latitude"]
        let longitude = app.textFields["Longitude"]
        let apply = app.buttons["Apply"]
        let zonePicker = app.buttons["miqat.location.timezone"]
        let savedZone = app.descendants(matching: .any)["miqat.location.saved-timezone"].firstMatch

        tap(custom)
        XCTAssertTrue(latitude.waitForExistence(timeout: 10))
        let originalLatitude = latitude.value as? String
        let originalZoneLabel = zonePicker.label
        let originalZoneValue = zonePicker.value as? String
        replace(latitude, with: "30.0501")
        tap(zonePicker)
        search("Africa/Cairo", in: app)
        tap(app.buttons["Africa/Cairo"])
        tap(app.buttons["Cancel"])

        tap(custom)
        XCTAssertTrue(latitude.waitForExistence(timeout: 10))
        XCTAssertEqual(latitude.value as? String, originalLatitude)
        XCTAssertEqual(zonePicker.label, originalZoneLabel)
        XCTAssertEqual(zonePicker.value as? String, originalZoneValue)

        replace(latitude, with: "999")
        XCTAssertFalse(apply.isEnabled)
        replace(latitude, with: "30.0501")
        replace(longitude, with: "31.2401")
        XCTAssertTrue(apply.isEnabled)
        tap(zonePicker)
        search("Africa/Cairo", in: app)
        tap(app.buttons["Africa/Cairo"])
        let cairoSelected = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@ OR label CONTAINS %@",
            "Africa/Cairo", "Africa/Cairo"), object: zonePicker)
        XCTAssertEqual(XCTWaiter.wait(for: [cairoSelected], timeout: 10), .completed)
        XCTAssertEqual(latitude.value as? String, "30.0501")
        XCTAssertEqual(longitude.value as? String, "31.2401")
        tap(apply)
        XCTAssertTrue(savedZone.waitForExistence(timeout: 10))
        XCTAssertEqual(savedZone.value as? String, "Africa/Cairo")
        tap(app.buttons["miqat.location.confirm"])
        XCTAssertTrue(app.buttons["Continue"].isEnabled)
        tap(app.buttons["Skip"])

        app.terminate()
        app.launch()
        tap(app.buttons["Finish setting up Miqat"])
        XCTAssertTrue(savedZone.waitForExistence(timeout: 10))
        XCTAssertEqual(savedZone.value as? String, "Africa/Cairo")
        XCTAssertTrue(app.buttons["Continue"].isEnabled)
        tap(custom)
        XCTAssertTrue(latitude.waitForExistence(timeout: 10))
        XCTAssertEqual(latitude.value as? String, "30.0501")
        XCTAssertEqual(longitude.value as? String, "31.2401")
    }

    @MainActor
    func testCairoTimetableMatchesAndroid() throws {
        let cairo = try XCTUnwrap(TimeZone(identifier: "Africa/Cairo"))
        var civil = Calendar(identifier: .gregorian)
        civil.timeZone = cairo
        let reference = try XCTUnwrap(civil.date(from: DateComponents(year: 2026, month: 11, day: 12, hour: 12)))
        let today = civil.startOfDay(for: .now)
        let distance = try XCTUnwrap(civil.dateComponents([.day], from: today, to: civil.startOfDay(for: reference)).day)
        // shortcut: the frozen Android date must be reachable in the calendar, refresh the vector when it ages out.
        try XCTSkipIf(abs(distance) > 366, "The frozen Cairo date is outside the calendar's navigation range.")
        try XCTSkipIf(TimeZone.current.secondsFromGMT(for: reference) == cairo.secondsFromGMT(for: reference),
                      "Use a simulator with a different UTC offset from Cairo.")

        let app = launch()
        tap(app.buttons["Get started"])
        tap(app.buttons["Custom coordinates"])
        tap(app.descendants(matching: .any)["miqat.location.timezone"].firstMatch)
        search("Africa/Cairo", in: app)
        tap(app.buttons["Africa/Cairo"])
        tap(app.buttons["Apply"])
        let savedZone = app.descendants(matching: .any)["miqat.location.saved-timezone"].firstMatch
        XCTAssertTrue(savedZone.waitForExistence(timeout: 10))
        XCTAssertEqual(savedZone.value as? String, "Africa/Cairo")
        tap(app.buttons["miqat.location.confirm"])
        let alerts = scheduledAlerts(in: app)
        setSwitch(alerts, enabled: false)
        tap(app.buttons["Continue"])
        finishSetup(in: app)

        let calendarLink = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", " AH")).firstMatch
        reveal(calendarLink, in: app)
        tap(calendarLink)
        XCTAssertTrue(app.navigationBars["Hijri calendar"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.buttons["prayer.today"].label, "Today")

        var hijri = Calendar(identifier: .islamicUmmAlQura)
        hijri.timeZone = cairo
        let currentMonth = try XCTUnwrap(hijri.dateInterval(of: .month, for: today)?.start)
        let targetMonth = try XCTUnwrap(hijri.dateInterval(of: .month, for: reference)?.start)
        let months = try XCTUnwrap(hijri.dateComponents([.month], from: currentMonth, to: targetMonth).month)
        let monthButton = app.buttons[months < 0 ? "Previous month" : "Next month"]
        for _ in 0..<abs(months) { tap(monthButton) }
        let hijriDay = hijri.component(.day, from: reference)
        let day = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "\(hijriDay) Jumada al-Akhirah 1448 AH"))
        tap(day.firstMatch)

        let date = NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@ AND label CONTAINS %@ AND label CONTAINS %@",
                               "Thu", "Nov", "12", "2026")
        reveal(app.staticTexts.matching(date).firstMatch, in: app)
        // Android's PhoneScheduleCheck fixture for Cairo on 2026-11-12.
        let expected = [("Fajr", "4:48 AM"), ("Sunrise", "6:17 AM"), ("Dhuhr", "11:40 AM"),
                        ("Asr", "2:39 PM"), ("Maghrib", "5:00 PM"), ("Isha", "6:20 PM")]
        for (prayer, time) in expected {
            let name = app.staticTexts[prayer]
            reveal(name, in: app)
            let timePattern = time.replacingOccurrences(of: " ", with: "\\s+")
            let displayed = app.staticTexts.matching(NSPredicate(format: "label MATCHES %@", timePattern)).firstMatch
            XCTAssertTrue(displayed.isHittable, "\(prayer) should show \(time)")
            XCTAssertEqual(name.frame.midY, displayed.frame.midY, accuracy: 2, "\(prayer) row")
        }
    }

    @MainActor
    private func checkSettingsFile(in app: XCUIApplication) {
        tap(app.buttons["phone.radio.open"])
        tap(app.buttons["radio.play"])
        let status = app.staticTexts["radio.status"]
        waitForRadioStatus(status, "On air", owner: .radio)
        tap(app.buttons["radio.pause"])
        waitForRadioStatus(status, "Paused", owner: .radio)
        tap(app.tabBars.buttons["Settings"])
        tap(app.buttons["files.open"])
        let save = app.buttons["files.export"]
        let share = app.buttons["files.share"]
        XCTAssertTrue(save.waitForExistence(timeout: 10) && !save.isEnabled && !share.isEnabled)
        tap(app.buttons["files.select-all"])
        XCTAssertTrue(save.isEnabled && share.isEnabled)
        tap(app.buttons["files.clear"])
        let load = app.buttons["files.import"]
        tap(load)
        let category = app.descendants(matching: .any)["files.category.phone_fasting"].firstMatch
        XCTAssertFalse(load.isEnabled)
        tap(category)
        XCTAssertTrue(load.isEnabled)
        tap(app.buttons["files.category.phone_radio"])
        XCTAssertTrue(category.isSelected)
        tap(load)
        let warning = app.staticTexts["Overwrite the selected settings on this phone?"]
        XCTAssertTrue(warning.waitForExistence(timeout: 10))
        tap(app.navigationBars["Import settings"].buttons["Cancel"].firstMatch)
        let dismissed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: warning)
        XCTAssertEqual(XCTWaiter.wait(for: [dismissed], timeout: 10), .completed)
        tap(load)
        tap(app.buttons["files.overwrite"])
        XCTAssertTrue(app.staticTexts["Settings saved"].waitForExistence(timeout: 10))
        tap(app.tabBars.buttons["Prayer"])
        XCTAssertTrue(app.switches["radio.resume"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.switches["radio.resume"].value as? String, "1")
        XCTAssertFalse(status.exists, "Importing a new station must close the paused stream")
        tap(app.tabBars.buttons["Settings"])
        tap(app.navigationBars["Settings files"].buttons.firstMatch)
        tap(app.buttons["Fasting reminders"])
        let mondays = app.switches["Mondays and Thursdays"]
        reveal(mondays, in: app)
        XCTAssertEqual(mondays.value as? String, "1")
        XCTAssertEqual(app.switches["White Days · 13–15 Hijri"].value as? String, "1")
    }

    @MainActor
    func testOfflinePhoneSettingsAndTVDemo() {
        let fixture = launch(fixture: true, manageApps: true)
        tap(fixture.buttons["Get started"])
        tap(fixture.buttons["Set up later"])
        finishSetup(in: fixture)
        tap(fixture.tabBars.buttons["TV"])
        checkUnverifiedManageTVApps(in: fixture, arabic: false)
        fixture.terminate()
        fixture.launchEnvironment.removeValue(forKey: "MIQAT_MANAGE_APPS")
        fixture.launchEnvironment["MIQAT_MANUAL_APK"] = "1"
        fixture.launchEnvironment["MIQAT_LG_UPDATE"] = "1"
        fixture.launchEnvironment["MIQAT_PHONE_SETTINGS"] = """
        {"format":"tv.miqat.phone.settings","version":1,"settings":{"fasting.white-days":"true","fasting.monday-thursday":"true","radio.resume":"true","radio.station":"nablus","display.size":"120"}}
        """
        fixture.launch()
        checkSettingsFile(in: fixture)
        tap(fixture.tabBars.buttons["TV"])
        tap(fixture.buttons["Set up my TV"])
        tap(fixture.buttons["Install Miqat on Android TV"])
        let localAPK = fixture.buttons["Choose a local package"]
        let download = fixture.buttons["Download latest TV build"]
        let connect = fixture.buttons["Connect to TV"]
        XCTAssertTrue(localAPK.waitForExistence(timeout: 10) && localAPK.isEnabled && download.isEnabled)
        XCTAssertTrue(fixture.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", "APK to USB")).firstMatch.exists)
        XCTAssertFalse(connect.exists)
        tap(fixture.navigationBars["Check for updates"].buttons.firstMatch)
        tap(fixture.buttons["Install Miqat on LG webOS"])
        let address = fixture.textFields["TV IP address"]
        XCTAssertTrue(address.waitForExistence(timeout: 10) && !address.isEnabled)
        XCTAssertEqual(address.value as? String, "192.168.1.70")
        XCTAssertFalse(localAPK.exists || download.exists)
        reveal(connect, in: fixture)
        tap(connect)
        XCTAssertTrue(fixture.staticTexts["Reopen Miqat on the selected TV to continue."].waitForExistence(timeout: 10))
        XCTAssertFalse(localAPK.exists || download.exists)
        fixture.terminate()

        let app = launch()
        tap(app.buttons["Get started"])
        tap(app.buttons["Set up later"])
        checkBackgroundChoices(in: app, arabic: false)
        finishSetup(in: app)

        let settings = app.tabBars.buttons["Settings"]
        let tvs = app.tabBars.buttons["TV"]
        let fasting = app.buttons["Fasting reminders"]
        let fastingDays = app.switches["Mondays and Thursdays"]
        tap(settings)
        tap(app.buttons["Appearance & display"])
        let appearance = app.navigationBars["Appearance & display"]
        let applyTheme = app.buttons["appearance.apply"]
        let aurora = app.buttons["appearance.preset.aurora"]
        XCTAssertFalse(app.buttons["appearance.theme.aurora"].exists)
        tap(aurora)
        reveal(applyTheme, in: app)
        XCTAssertTrue(applyTheme.isEnabled)
        tap(appearance.buttons.firstMatch)
        tap(app.buttons["Appearance & display"])
        reveal(applyTheme, in: app)
        XCTAssertFalse(applyTheme.isEnabled, "Reopening discards the unapplied preview")
        tap(aurora)
        reveal(applyTheme, in: app)
        tap(applyTheme)
        XCTAssertFalse(applyTheme.isEnabled, "Apply saves the preview")
        checkAppearanceHome(in: app, arabic: false)
        tap(settings)
        checkAppearanceRotation(in: app, arabic: false)
        checkHomeLayout(in: app, arabic: false)
        tap(appearance.buttons.firstMatch)
        tap(app.buttons["Appearance & display"])
        checkClockScreen(in: app, arabic: false)
        tap(appearance.buttons.firstMatch)
        tap(app.buttons["Appearance & display"])
        checkCustomTheme(in: app, arabic: false)
        tap(appearance.buttons.firstMatch)
        checkSystemClock(in: app)
        tap(fasting)
        reveal(fastingDays, in: app)
        XCTAssertEqual(fastingDays.value as? String, "0")
        setSwitch(fastingDays, enabled: true)

        let demo = app.switches["Try demo TVs"]
        let android = app.buttons["Android / Google TV"]
        tap(tvs)
        let pair = app.buttons["Pair a TV"]
        let setupTV = app.buttons["Set up my TV"]
        XCTAssertTrue(pair.isHittable && setupTV.isHittable)
        XCTAssertEqual(pair.frame.midY, setupTV.frame.midY, accuracy: 2)
        XCTAssertLessThan(pair.frame.midX, setupTV.frame.midX)
        tap(pair)
        let pairing = app.navigationBars["Pair a TV"]
        XCTAssertTrue(pairing.waitForExistence(timeout: 10))
        tap(pairing.buttons.firstMatch)

        tap(setupTV)
        for option in ["Install Miqat on Android TV", "Install Miqat on LG webOS", "Find Android TV", "Download latest TV build"] {
            XCTAssertTrue(app.buttons[option].waitForExistence(timeout: 10))
        }
        tap(app.navigationBars["Set up my TV"].buttons.firstMatch)

        reveal(demo, in: app)
        XCTAssertEqual(demo.value as? String, "0")
        setSwitch(demo, enabled: true)
        reveal(android, in: app)
        let lg = app.buttons["LG webOS"]
        XCTAssertTrue(lg.isHittable)
        XCTAssertEqual(android.frame.midY, lg.frame.midY, accuracy: 2)
        XCTAssertGreaterThan(android.frame.height, 80)
        tap(android)
        XCTAssertTrue(app.navigationBars["Android / Google TV"].waitForExistence(timeout: 10))
        tap(app.segmentedControls.buttons["Remote"])
        reveal(app.buttons["Home"], in: app)
        checkRemoteStops(in: app, arabic: false)

        app.terminate()
        app.launch()
        tap(settings)
        tap(fasting)
        reveal(fastingDays, in: app)
        XCTAssertEqual(fastingDays.value as? String, "1")
        tap(app.navigationBars["Fasting reminders"].buttons.firstMatch)

        let resetTitle = "Reset phone prayer settings"
        let reset = app.buttons[resetTitle]
        reveal(reset, in: app)
        tap(reset)
        tap(app.alerts.buttons[resetTitle])
        tap(app.buttons["Get started"])
        tap(app.buttons["Set up later"])
        finishSetup(in: app)

        tap(settings)
        tap(fasting)
        reveal(fastingDays, in: app)
        XCTAssertEqual(fastingDays.value as? String, "0")
        tap(tvs)
        reveal(demo, in: app)
        XCTAssertEqual(demo.value as? String, "1")
        reveal(android, in: app)
        reveal(demo, in: app)
        setSwitch(demo, enabled: false)
        XCTAssertEqual(demo.value as? String, "0")
        XCTAssertFalse(android.exists)
        tap(settings)
        tap(app.navigationBars["Fasting reminders"].buttons.firstMatch)
        checkUnavailableClock(in: app, arabic: false)
    }

    @MainActor
    private func checkRemoteStops(in app: XCUIApplication, arabic: Bool) {
        let disconnect = app.buttons[arabic ? "قطع اتصال التلفاز التجريبي" : "Disconnect demo TV"]
        reveal(disconnect, in: app, direction: .down)
        tap(disconnect)
        let titles = arabic ? ["إذاعة القرآن", "معاينة الأذان · ١٢ ثانية"] : ["Quran radio", "Adhan preview · 12 seconds"]
        for title in titles {
            let stop = app.buttons[(arabic ? "إيقاف · " : "Stop · ") + title]
            reveal(stop, in: app)
            XCTAssertTrue(stop.isEnabled)
            XCTAssertFalse(app.buttons[(arabic ? "تشغيل · " : "Play · ") + title].isEnabled)
            tap(stop)
        }
    }

    @MainActor
    func testCustomThemeInArabic() {
        let app = launch(language: "ar", region: "EG")
        tap(app.buttons["ابدأ الآن"])
        tap(app.buttons["الإعداد لاحقاً"])
        finishSetup(in: app, arabic: true)
        tap(app.tabBars.buttons["الإعدادات"])
        tap(app.buttons["المظهر والعرض"])
        checkCustomTheme(in: app, arabic: true)
    }

    @MainActor
    private func checkCustomTheme(in app: XCUIApplication, arabic: Bool) {
        let title = arabic ? "المظهر والعرض" : "Appearance & display"
        let screen = app.navigationBars[title]
        let customize = app.buttons[arabic ? "تخصيص" : "Customize"]
        let apply = app.buttons["appearance.apply"]
        let edit = app.buttons["appearance.theme.edit"]
        let importFile = app.buttons["appearance.theme.import"]
        let custom = app.buttons["appearance.theme.custom"]
        let rail = app.descendants(matching: .any)["appearance.theme"].firstMatch
        let done = app.buttons["appearance.theme.done"]
        let accent = app.textFields["theme.colour.gold-400"]
        let hexInput = CGVector(dx: 0.35, dy: 0.7)

        func openFirstPalette() {
            reveal(customize, in: app)
            tap(customize)
            reveal(rail, in: app)
            reveal(custom, in: rail, direction: arabic ? .right : .left)
            XCTAssertTrue(importFile.exists)
            XCTAssertEqual(custom.label, arabic ? "مخصصة" : "Custom")
            tap(custom)
            reveal(accent, in: app)
            replace(accent, with: "#111111", at: hexInput)
            XCTAssertEqual(accent.value as? String, "#111111")
            XCTAssertFalse(done.isEnabled)
            replace(accent, with: "#8EDBD2", at: hexInput)
            XCTAssertEqual(accent.value as? String, "#8EDBD2")
            XCTAssertTrue(done.isEnabled)
            tap(done)
        }

        openFirstPalette()
        reveal(apply, in: app)
        XCTAssertTrue(apply.isEnabled)
        tap(screen.buttons.firstMatch)
        tap(app.buttons[title])
        openFirstPalette()
        reveal(apply, in: app)
        tap(apply)
        XCTAssertFalse(apply.isEnabled)
        tap(screen.buttons.firstMatch)
        tap(app.buttons[title])
        reveal(customize, in: app)
        tap(customize)
        reveal(edit, in: app)
        tap(edit)
        reveal(accent, in: app)
        XCTAssertEqual(accent.value as? String, "#8EDBD2")
        replace(accent, with: "#E3C07D", at: hexInput)
        XCTAssertEqual(accent.value as? String, "#E3C07D")
        tap(done)
        reveal(apply, in: app)
        XCTAssertTrue(apply.isEnabled)

        let home = app.buttons["appearance.home"]
        reveal(home, in: app)
        tap(home)
        XCTAssertTrue(app.tabBars.buttons[arabic ? "الصلاة" : "Prayer"].isSelected)
        tap(app.tabBars.buttons[arabic ? "الإعدادات" : "Settings"])
        reveal(customize, in: app, direction: .down)
        tap(customize)
        let scenes = app.scrollViews["appearance.background"]
        reveal(scenes, in: app)
        guard let scene = scenes.buttons.allElementsBoundByIndex.first(where: { $0.isHittable && !$0.isSelected }) else {
            XCTFail("Customize shows another background beside the selected one")
            return
        }
        tap(scene)
        reveal(apply, in: app)
        XCTAssertTrue(apply.isEnabled)
        tap(apply)
        tap(screen.buttons.firstMatch)
        tap(app.buttons[title])
        reveal(customize, in: app)
        tap(customize)
        reveal(edit, in: app)
        tap(edit)
        reveal(accent, in: app)
        XCTAssertEqual(accent.value as? String, "#8EDBD2", "Open Home discarded the unapplied palette")
        tap(app.buttons[arabic ? "إلغاء" : "Cancel"])
    }

    @MainActor
    private func checkSystemClock(in app: XCUIApplication) {
        let appearance = app.navigationBars["Appearance & display"]
        let clock = app.descendants(matching: .any)["display.clock"].firstMatch
        let clockSystem = clock.buttons["System"]
        let twelveHours = clock.buttons["12"]
        let twentyFourHours = clock.buttons["24"]
        let cycle = Locale.autoupdatingCurrent.hourCycle
        let uses24Hours = cycle == .zeroToTwentyThree || cycle == .oneToTwentyFour

        tap(app.buttons["Appearance & display"])
        reveal(clockSystem, in: app)
        XCTAssertTrue(twelveHours.isSelected, "The default clock remains 12-hour")
        tap(uses24Hours ? twelveHours : twentyFourHours)
        tap(appearance.buttons.firstMatch)

        tap(app.buttons["Prayer alerts"])
        let quiet = app.switches["Use quiet hours"]
        reveal(quiet, in: app)
        setSwitch(quiet, enabled: true)
        let quietStart = app.buttons["phone_quiet_start"]
        reveal(quietStart, in: app)
        XCTAssertEqual((quietStart.value as? String)?.split(whereSeparator: \.isWhitespace).joined(separator: " "),
                       uses24Hours ? "10:00 PM" : "22:00")
        tap(app.navigationBars["Prayer alerts"].buttons.firstMatch)

        tap(app.buttons["Appearance & display"])
        reveal(clockSystem, in: app)
        tap(clockSystem)
        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["Settings"])
        tap(app.buttons["Appearance & display"])
        reveal(clockSystem, in: app)
        XCTAssertTrue(clockSystem.isSelected, "The System choice survives a relaunch")
        tap(appearance.buttons.firstMatch)

        tap(app.buttons["Prayer alerts"])
        reveal(quietStart, in: app)
        XCTAssertEqual((quietStart.value as? String)?.split(whereSeparator: \.isWhitespace).joined(separator: " "),
                       uses24Hours ? "22:00" : "10:00 PM")
        tap(app.navigationBars["Prayer alerts"].buttons.firstMatch)
    }

    @MainActor
    func testQiblaWithSimulatedCairoLocation() {
        let app = launch()
        tap(app.buttons["Get started"])
        tap(app.buttons["Set up later"])
        finishSetup(in: app)

        XCUIDevice.shared.location = XCUILocation(location: CLLocation(latitude: 30.0444, longitude: 31.2357))
        defer { XCUIDevice.shared.location = nil }
        tap(app.buttons["Qibla"])
        XCTAssertTrue(app.navigationBars["Qibla"].waitForExistence(timeout: 10))
        let bearing = app.staticTexts["136.1°"]
        XCTAssertTrue(bearing.waitForExistence(timeout: 18))
        tap(app.buttons["Map"])
        XCTAssertTrue(app.buttons["Compass"].waitForExistence(timeout: 10))
        XCTAssertTrue(bearing.isHittable)
        tap(app.buttons["Compass"])
        XCTAssertTrue(bearing.isHittable)
    }

    @MainActor
    private func cityDefault(in app: XCUIApplication, label: String, select: Bool) {
        let picker = app.buttons["prayer.method"]
        reveal(picker, in: app)
        if select {
            tap(picker)
            tap(app.buttons[label])
        }
        XCTAssertEqual(picker.value as? String, label)
        let city = app.descendants(matching: .any)["miqat.location.city"].firstMatch
        reveal(city, in: app, direction: .down)
    }

    @MainActor
    private func search(_ text: String, in app: XCUIApplication) {
        let field = app.searchFields.firstMatch
        reveal(field, in: app, direction: .down)
        tap(field)
        field.typeText(text)
    }

    @MainActor
    private func replace(_ field: XCUIElement, with text: String, at offset: CGVector? = nil,
                         file: StaticString = #filePath, line: UInt = #line) {
        if let offset {
            field.coordinate(withNormalizedOffset: offset).tap()
        } else {
            tap(field, file: file, line: line)
        }
        guard let old = field.value as? String else {
            XCTFail("Missing value for \(field.identifier)", file: file, line: line)
            return
        }
        if !old.isEmpty && old != field.placeholderValue {
            if offset == nil {
                field.tap(withNumberOfTaps: 3, numberOfTouches: 1)
                field.typeText(XCUIKeyboardKey.delete.rawValue)
            } else {
                field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: old.count))
            }
        }
        let current = field.value as? String
        XCTAssertTrue(current != nil && (current == "" || current == field.placeholderValue),
                      "Clear the previous value before typing \(text)", file: file, line: line)
        field.typeText(text)
    }

    @MainActor
    private func checkNotificationChoice(allow: Bool) {
        let app = launch(fixture: true, scheduledVoice: allow ? "alqatami" : nil)
        tap(app.buttons["Get started"])
        tap(app.buttons["miqat.location.confirm"])
        tap(app.buttons["Continue"])

        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let permission = springboard.alerts.containing(.button, identifier: "Allow").firstMatch
        XCTAssertTrue(permission.waitForExistence(timeout: 15))
        if allow {
            tap(permission.buttons["Allow"])
        } else {
            let deny = NSPredicate(format: "label IN %@", ["Don't Allow", "Don’t Allow"])
            tap(permission.buttons.matching(deny).firstMatch)
        }
        finishSetup(in: app)

        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["Settings"])
        XCTAssertFalse(app.buttons["Prayer time offsets"].exists)
        checkDeviceHealth(in: app, located: true, alerts: allow, permission: allow ? "Allowed" : "Blocked")
        tap(app.buttons["Prayer alerts"])
        let alerts = app.switches["Scheduled alerts"]
        XCTAssertTrue(alerts.waitForExistence(timeout: 10))
        XCTAssertEqual(alerts.value as? String, allow ? "1" : "0")
        let offsets = app.buttons["Prayer time offsets"]
        reveal(offsets, in: app)
        tap(offsets)
        let page = app.navigationBars["Prayer time offsets"]
        XCTAssertTrue(page.waitForExistence(timeout: 10))
        if !allow { checkResetOffsets(in: app) }
        tap(page.buttons.firstMatch)
        XCTAssertTrue(app.navigationBars["Prayer alerts"].waitForExistence(timeout: 10))
        XCTAssertEqual(alerts.value as? String, allow ? "1" : "0")
        if !allow {
            checkAlertPresentation(app, arabic: false)
            checkCallScreenClose(app, arabic: false)
        }
        checkTestPreviews(app, arabic: false, notificationsAllowed: allow)
        if allow {
            tap(app.tabBars.buttons["Prayer"])
            checkRadioControls(app, arabic: false)
            checkRadioAfterAdhan(app)
        }
    }

    @MainActor
    private func checkRadioControls(_ app: XCUIApplication, arabic: Bool) {
        let open = app.buttons["phone.radio.open"]
        let playback = app.switches["radio.playback"]
        let resume = app.switches["radio.resume"]
        let stop = app.buttons["radio.stop"]
        let status = app.staticTexts["radio.status"]
        tap(open)
        XCTAssertTrue(playback.waitForExistence(timeout: 10))
        XCTAssertEqual(playback.value as? String, "0")
        XCTAssertEqual(resume.value as? String, "0")
        XCTAssertEqual(resume.label, arabic ? "الاستئناف بعد الأذان" : "Resume after Adhan")
        XCTAssertFalse(status.exists)
        setSwitch(playback, enabled: true, arabic: arabic)
        waitForRadioStatus(status, arabic ? "على الهواء" : "On air", owner: .radio)
        tap(app.buttons["radio.pause"])
        XCTAssertEqual(playback.value as? String, "0")
        XCTAssertTrue(stop.exists)
        tap(app.buttons["radio.play"])
        waitForRadioStatus(status, arabic ? "على الهواء" : "On air", owner: .radio)
        setSwitch(playback, enabled: false, arabic: arabic)
        XCTAssertFalse(status.exists)
        XCTAssertFalse(stop.exists)
        setSwitch(resume, enabled: true, arabic: arabic)
        tap(app.buttons["radio.play"])
        waitForRadioStatus(status, arabic ? "على الهواء" : "On air", owner: .radio)
        app.terminate()
        app.launch()
        tap(open)
        XCTAssertTrue(resume.waitForExistence(timeout: 10))
        XCTAssertEqual(resume.value as? String, "1")
        XCTAssertEqual(playback.value as? String, "0")
        XCTAssertFalse(status.exists)
        setSwitch(resume, enabled: false, arabic: arabic)
    }

    @MainActor
    private func checkRadioAfterAdhan(_ app: XCUIApplication) {
        let playback = app.switches["radio.playback"]
        let resume = app.switches["radio.resume"]
        let play = app.buttons["radio.play"]
        let status = app.staticTexts["radio.status"]

        tap(play)
        waitForRadioStatus(status, "On air", owner: .radio)
        tap(app.buttons["radio.pause"])
        waitForRadioStatus(status, "Paused", owner: .radio)
        openPhoneTestsFromRadio(app)
        let localPreview = app.buttons["tests.adhan-full"]
        reveal(localPreview, in: app)
        tap(localPreview)
        XCTAssertTrue(app.staticTexts["phone.test.playing"].waitForExistence(timeout: 8))
        tap(app.tabBars.buttons["Prayer"])
        tap(app.buttons["phone.radio.open"])
        waitForRadioStatus(status, "Paused", owner: .none)

        for enabled in [false, true] {
            if enabled { setSwitch(resume, enabled: true) }
            tap(play)
            waitForRadioStatus(status, "On air", owner: .radio)
            startTestAdhanWithRadioOpen(app)
            waitForRadioStatus(status, "Paused for Adhan", owner: .adhan, timeout: 45)
            waitForRadioStatus(status, enabled ? "On air" : "Paused", owner: enabled ? .radio : .none)
            XCTAssertEqual(playback.value as? String, enabled ? "1" : "0")
        }
        tap(app.buttons["radio.stop"])
        XCTAssertFalse(status.exists)

        tap(play)
        waitForRadioStatus(status, "On air", owner: .radio)
        startTestAdhanWithRadioOpen(app)
        waitForRadioStatus(status, "Paused for Adhan", owner: .adhan, timeout: 45)
        setSwitch(playback, enabled: false)
        let adhanFinished = XCTNSPredicateExpectation(predicate: NSPredicate(format: "enabled == true"), object: play)
        XCTAssertEqual(XCTWaiter.wait(for: [adhanFinished], timeout: 15), .completed)
        XCTAssertFalse(status.exists)
    }

    @MainActor
    private func startTestAdhanWithRadioOpen(_ app: XCUIApplication) {
        openPhoneTestsFromRadio(app)
        let background = app.buttons["tests.background"]
        reveal(background, in: app)
        tap(background)
        let countdown = app.staticTexts["phone.test.countdown"]
        XCTAssertTrue(countdown.waitForExistence(timeout: 5), "Test Adhan did not start a countdown")
        tap(app.tabBars.buttons["Prayer"])
        tap(app.buttons["phone.radio.open"])
    }

    @MainActor
    private func openPhoneTestsFromRadio(_ app: XCUIApplication) {
        tap(app.navigationBars.buttons["Done"])
        tap(app.tabBars.buttons["Settings"])
        let alerts = app.buttons["Prayer alerts"]
        if alerts.isHittable { tap(alerts) }
        if app.navigationBars["Prayer alerts"].exists {
            let entry = app.buttons["tests.open"]
            reveal(entry, in: app)
            tap(entry)
        }
    }

    @MainActor
    private func waitForRadioStatus(_ status: XCUIElement, _ label: String, owner: PlaybackOwner, timeout: TimeInterval = 15) {
        let observation = PlaybackObservation()
        let labelMatches = NSPredicate(format: "exists == true AND label == %@", label)
        let matching = NSPredicate { element, _ in
            labelMatches.evaluate(with: element) && observation.owner == owner
        }
        let expected = XCTNSPredicateExpectation(predicate: matching, object: status)
        let result = XCTWaiter.wait(for: [expected], timeout: timeout)
        XCTAssertEqual(result, .completed, "Expected '\(label)' and Now Playing owner '\(owner)', found '\(status.debugDescription)' with owner '\(observation.owner)'")
    }

    @MainActor
    private func checkTestPreviews(_ app: XCUIApplication, arabic: Bool, notificationsAllowed: Bool) {
        let entry = app.buttons["tests.open"]
        reveal(entry, in: app)
        tap(entry)
        let chooser = app.descendants(matching: .any)["tests.prayer"].firstMatch
        tap(chooser)
        XCTAssertFalse(app.buttons[arabic ? "الشروق" : "Sunrise"].exists)
        tap(app.buttons[arabic ? "الفجر" : "Fajr"])
        let cancel = app.buttons["tests.cancel"]
        if notificationsAllowed {
            let background = app.buttons["tests.background"]
            let countdown = app.staticTexts["phone.test.countdown"]
            reveal(background, in: app)
            let started = ProcessInfo.processInfo.systemUptime
            background.tap()
            XCTAssertTrue(countdown.waitForExistence(timeout: 8))
            let playing = app.staticTexts["phone.test.playing"]
            XCTAssertTrue(playing.waitForExistence(timeout: 45))
            XCTAssertEqual(playing.value as? String, "Fajr")
            XCTAssertGreaterThanOrEqual(ProcessInfo.processInfo.systemUptime - started, 29,
                                       "The scheduled Adhan played early")
            XCTAssertTrue(background.waitForExistence(timeout: 12))
            XCTAssertTrue(app.buttons["tests.adhan-short"].exists)
            XCTAssertFalse(countdown.exists)
            reveal(background, in: app)
            background.tap()
            XCTAssertTrue(countdown.waitForExistence(timeout: 8))
            reopenPhoneTestsAfterRelaunch(app)
            XCTAssertTrue(countdown.waitForExistence(timeout: 8))
            tap(cancel)
            XCTAssertFalse(countdown.exists)

            reveal(background, in: app)
            let deadline = ProcessInfo.processInfo.systemUptime + 30
            background.tap()
            XCTAssertTrue(countdown.waitForExistence(timeout: 8))
            tap(cancel)
            XCTAssertFalse(countdown.exists)
            reopenPhoneTestsAfterRelaunch(app)
            let resumedAt = ProcessInfo.processInfo.systemUptime
            XCTAssertLessThan(resumedAt, deadline, "Reopen before the original notification deadline")
            let unexpectedDelivery = [countdown, playing].map { element in
                let expectation = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == true"), object: element)
                expectation.isInverted = true
                return expectation
            }
            XCTAssertEqual(XCTWaiter.wait(for: unexpectedDelivery, timeout: deadline + 2 - resumedAt), .completed)
        } else {
            let status = app.staticTexts["phone.test.playing"]
            let short = app.buttons["tests.adhan-short"]
            let started = Date.now
            tap(short)
            XCTAssertTrue(status.waitForExistence(timeout: 8))
            let ended = NSPredicate(format: "exists == false")
            XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: ended, object: status)],
                                          timeout: 17), .completed)
            XCTAssertGreaterThan(Date.now.timeIntervalSince(started), 10)
            let full = app.buttons["tests.adhan-full"]
            tap(full)
            XCTAssertTrue(status.waitForExistence(timeout: 8))
            XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: ended, object: status)],
                                          timeout: 12.5), .timedOut)
            tap(cancel)
            XCTAssertFalse(status.exists)
            for id in ["tests.spoken", "tests.announcement"] {
                let clip = app.buttons[id]
                reveal(clip, in: app)
                tap(clip)
                XCTAssertTrue(status.waitForExistence(timeout: 3))
                XCTAssertTrue(clip.waitForExistence(timeout: 9))
                XCTAssertFalse(app.staticTexts["phone.test.preview-failed"].exists)
            }
        }
        tap(app.navigationBars.buttons.firstMatch)
    }

    @MainActor
    private func reopenPhoneTestsAfterRelaunch(_ app: XCUIApplication) {
        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["Settings"])
        let alerts = app.buttons["Prayer alerts"]
        reveal(alerts, in: app)
        tap(alerts)
        let entry = app.buttons["tests.open"]
        reveal(entry, in: app)
        tap(entry)
    }

    @MainActor
    private func checkCallScreenClose(_ app: XCUIApplication, arabic: Bool) {
        let close = app.descendants(matching: .any)["reminders.close"].firstMatch
        let title = arabic ? "إغلاق شاشة الأذان" : "Close the call screen"
        let afterAdhan = arabic ? "بعد الأذان" : "After adhan"
        let fiveMinutes = arabic ? "٥ د" : "5 min"
        func checkSelection(_ expected: String) {
            let label = close.label
            XCTAssertTrue(label.hasPrefix(title), "Unexpected call screen row: \(label)")
            XCTAssertTrue((close.value as? String) == expected || label.hasSuffix(expected),
                          "The call screen row must announce \(expected)")
        }
        reveal(close, in: app)
        checkSelection(afterAdhan)
        tap(close)
        tap(app.buttons[fiveMinutes])
        checkSelection(fiveMinutes)
        tap(close)
        tap(app.buttons[afterAdhan])
        checkSelection(afterAdhan)
    }

    @MainActor
    private func checkAlertPresentation(_ app: XCUIApplication, arabic: Bool) {
        let before = app.descendants(matching: .any)["reminders.before"].firstMatch
        reveal(before, in: app)
        tap(before)
        let fifteen = arabic ? "١٥ د" : "15 min"
        tap(app.buttons[fifteen])
        let row = arabic ? "التنبيه قبل الصلاة" : "Remind me before prayer"
        let selection = NSPredicate(format: "value == %@ OR (label BEGINSWITH %@ AND label ENDSWITH %@)",
                                    fifteen, row, fifteen)
        let selected = XCTNSPredicateExpectation(predicate: selection, object: before)
        XCTAssertEqual(XCTWaiter.wait(for: [selected], timeout: 5), .completed,
                       "Expected \(fifteen) on \(row), found label '\(before.label)' and value '\(String(describing: before.value))'")
        let spoken = app.switches["reminders.spoken"]
        let masterAdhan = app.switches["reminders.adhan"]
        let announce = app.switches["reminders.announce"]
        let title = arabic ? "تنبيهات الصلاة" : "Prayer alerts"
        let alertsPage = app.navigationBars[title]
        if !alertsPage.exists { tap(app.navigationBars.buttons.firstMatch) }
        XCTAssertTrue(alertsPage.waitForExistence(timeout: 10))
        if !spoken.isHittable {
            tap(alertsPage.buttons.firstMatch)
            tap(app.buttons[title])
        }
        reveal(spoken, in: app)
        XCTAssertEqual(spoken.label, arabic ? "تذكير صوتي" : "Spoken reminder")
        XCTAssertEqual(spoken.value as? String, "0")
        reveal(masterAdhan, in: app)
        XCTAssertEqual(masterAdhan.value as? String, "1")
        reveal(spoken, in: app, direction: .down)
        setSwitch(spoken, enabled: true, arabic: arabic)
        reveal(masterAdhan, in: app)
        setSwitch(masterAdhan, enabled: false, arabic: arabic)
        reveal(announce, in: app)
        setSwitch(announce, enabled: true, arabic: arabic)
        let perPrayer = app.buttons["reminders.per-prayer"]
        reveal(perPrayer, in: app, direction: .down)
        tap(perPrayer)
        for prayer in ["fajr", "dhuhr", "asr", "maghrib", "isha"] {
            XCTAssertEqual(app.switches["prayer.adhan-\(prayer)"].value as? String, "1")
        }
        XCTAssertFalse(app.switches["prayer.adhan-sunrise"].exists)
        setSwitch(app.switches["prayer.adhan-fajr"], enabled: false, arabic: arabic)
        XCTAssertEqual(app.switches["prayer.adhan-dhuhr"].value as? String, "1")
        tap(app.navigationBars.buttons.firstMatch)
        reveal(masterAdhan, in: app, direction: .down)
        XCTAssertEqual(masterAdhan.value as? String, "0")
        let scheduled = app.switches["reminders.enabled"]
        reveal(scheduled, in: app, direction: .down)
        XCTAssertEqual(scheduled.value as? String, "0")
    }

    @MainActor
    private func setSwitch(_ control: XCUIElement, enabled: Bool, arabic: Bool = false) {
        XCTAssertTrue(control.waitForExistence(timeout: 10))
        let thumb = control.switches.firstMatch
        if thumb.exists {
            tap(thumb)
        } else {
            control.coordinate(withNormalizedOffset: CGVector(dx: arabic ? 0.1 : 0.9, dy: 0.5)).tap()
        }
        let updated = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", enabled ? "1" : "0"),
                                                object: control)
        XCTAssertEqual(XCTWaiter.wait(for: [updated], timeout: 5), .completed)
    }

    @MainActor
    private func checkResetOffsets(in app: XCUIApplication, arabic: Bool = false) {
        let fajr = app.textFields.matching(NSPredicate(format: "identifier == %@ OR label == %@",
            "offsets.fajr", arabic ? "الفجر" : "Fajr")).firstMatch
        let sunrise = app.textFields.matching(NSPredicate(format: "identifier == %@ OR label == %@",
            "offsets.sunrise", arabic ? "الشروق" : "Sunrise")).firstMatch
        let zero = arabic ? "٠" : "0"
        replace(fajr, with: "3\n")
        replace(sunrise, with: "-2\n")
        XCTAssertEqual(fajr.value as? String, arabic ? "٣" : "3")
        XCTAssertEqual(sunrise.value as? String, arabic ? "-٢" : "-2")

        let reset = app.buttons["offsets.reset"]
        reveal(reset, in: app)
        XCTAssertEqual(reset.label, arabic ? "إعادة الدقائق إلى الصفر" : "Reset adjustments")
        tap(reset)
        reveal(fajr, in: app, direction: .down)
        XCTAssertEqual(fajr.value as? String, zero)
        XCTAssertEqual(sunrise.value as? String, zero)

        app.terminate()
        app.launch()
        tap(app.tabBars.buttons[arabic ? "الإعدادات" : "Settings"])
        tap(app.buttons[arabic ? "تنبيهات الصلاة" : "Prayer alerts"])
        let offsets = app.buttons[arabic ? "تعديل مواقيت الصلاة بالدقائق" : "Prayer time offsets"]
        reveal(offsets, in: app)
        tap(offsets)
        XCTAssertEqual(fajr.value as? String, zero)
        XCTAssertEqual(sunrise.value as? String, zero)
    }

    @MainActor
    private func checkDeviceHealth(in app: XCUIApplication, arabic: Bool = false,
                                   located: Bool, alerts: Bool, permission: String) {
        let entry = app.buttons["device.health"]
        reveal(entry, in: app)
        tap(entry)
        let page = app.navigationBars[arabic ? "حالة الجهاز" : "Device health"]
        XCTAssertTrue(page.waitForExistence(timeout: 10))
        let location = app.descendants(matching: .any)["phone.health.location"].firstMatch
        XCTAssertTrue(location.waitForExistence(timeout: 10))
        XCTAssertEqual(location.label, arabic ? "موقع حساب الصلاة" : "Prayer location")
        let locationValue = located ? (arabic ? "مؤكّد" : "Confirmed") : (arabic ? "غير مؤكّد" : "Unconfirmed")
        XCTAssertEqual(location.value as? String, locationValue)
        let master = app.descendants(matching: .any)["phone.health.alerts"].firstMatch
        XCTAssertEqual(master.label, arabic ? "التنبيهات المجدولة" : "Scheduled alerts")
        let alertValue = alerts ? (arabic ? "تشغيل" : "On") : (arabic ? "إيقاف" : "Off")
        XCTAssertEqual(master.value as? String, alertValue)
        let delivery = app.descendants(matching: .any)["phone.health.notifications"].firstMatch
        XCTAssertTrue(delivery.waitForExistence(timeout: 10))
        let status = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", permission), object: delivery)
        XCTAssertEqual(XCTWaiter.wait(for: [status], timeout: 10), .completed)
        if permission == "Blocked" {
            XCTAssertTrue(app.buttons["phone.health.app-settings"].waitForExistence(timeout: 10))
        }
        if !located {
            XCTAssertTrue(app.buttons["الموقع والحساب"].exists)
            XCTAssertTrue(app.buttons["السماح بالإشعارات"].exists)
        }
        tap(page.buttons.firstMatch)
        XCTAssertTrue(app.navigationBars[arabic ? "الإعدادات" : "Settings"].waitForExistence(timeout: 10))
        let alertEntry = app.buttons[arabic ? "تنبيهات الصلاة" : "Prayer alerts"]
        reveal(alertEntry, in: app, direction: .down)
    }

    @MainActor
    func testAboutChangelogAndCredits() {
        checkAboutPages(arabic: false)
    }

    @MainActor
    func testAboutChangelogAndCreditsInArabic() {
        checkAboutPages(arabic: true)
    }

    @MainActor
    private func checkAboutPages(arabic: Bool) {
        let app = launch(language: arabic ? "ar" : "en", region: arabic ? "EG" : "US")
        tap(app.buttons[arabic ? "ابدأ الآن" : "Get started"])
        tap(app.buttons[arabic ? "الإعداد لاحقاً" : "Set up later"])
        finishSetup(in: app, arabic: arabic)
        tap(app.tabBars.buttons[arabic ? "الإعدادات" : "Settings"])
        let about = app.buttons[arabic ? "عن ميقات" : "About Miqat"]
        reveal(about, in: app)
        tap(about)
        let changelog = app.buttons[arabic ? "سجل التغييرات" : "Changelog"]
        reveal(changelog, in: app)
        tap(changelog)
        XCTAssertTrue(app.navigationBars[arabic ? "سجل التغييرات" : "Changelog"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", "0.8.0")).firstMatch.waitForExistence(timeout: 10))
        tap(app.navigationBars.buttons.firstMatch)
        let credits = app.buttons[arabic ? "شكر وتقدير" : "Credits"]
        reveal(credits, in: app)
        tap(credits)
        XCTAssertTrue(app.navigationBars[arabic ? "شكر وتقدير" : "Credits"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", "Batoul Apps")).firstMatch.waitForExistence(timeout: 10))
        let fonts = app.staticTexts[arabic ? "الخطوط" : "Fonts"]
        let amiri = app.staticTexts.containing(NSPredicate(format: "label BEGINSWITH %@",
            arabic ? "Amiri من خالد حسني" : "Amiri by Khaled Hosny")).firstMatch
        XCTAssertTrue(fonts.waitForExistence(timeout: 10))
        XCTAssertTrue(amiri.waitForExistence(timeout: 10))
        XCTAssertLessThan(fonts.frame.minY, amiri.frame.minY)
        XCTAssertFalse(app.staticTexts.containing(NSPredicate(format: "label BEGINSWITH %@", "• ")).firstMatch.exists)
    }

    @MainActor
    private func checkUnverifiedManageTVApps(in app: XCUIApplication, arabic: Bool) {
        let setup = arabic ? "إعداد تلفازي" : "Set up my TV"
        tap(app.buttons[setup])
        tap(app.buttons[arabic ? "تثبيت ميقات على تلفاز Android" : "Install Miqat on Android TV"])
        let refresh = app.buttons[arabic ? "تحديث من التلفاز" : "Refresh from TV"]
        let scan = app.buttons[arabic ? "مسح رمز التلفاز" : "Scan TV QR code"]
        let connect = app.buttons[arabic ? "الاتصال بالتلفاز" : "Connect to TV"]
        let reopen = app.staticTexts[arabic ? "أعد فتح ميقات على التلفاز المحدد للمتابعة."
            : "Reopen Miqat on the selected TV to continue."]
        XCTAssertTrue(reopen.waitForExistence(timeout: 10))
        reveal(refresh, in: app)
        XCTAssertTrue(reopen.isHittable)
        XCTAssertFalse(connect.exists || scan.exists)
        tap(app.buttons[arabic ? "تفعيل تصحيح الأخطاء عبر الشبكة" : "Enable network debugging"])
        reveal(refresh, in: app)
        tap(refresh)
        reveal(scan, in: app)
        XCTAssertFalse(reopen.exists || connect.exists || refresh.exists)
        tap(app.navigationBars[arabic ? "إدارة تطبيقات التلفاز" : "Manage TV apps"].buttons.firstMatch)
        tap(app.navigationBars[setup].buttons.firstMatch)
        XCTAssertTrue(app.buttons[setup].waitForExistence(timeout: 10))
    }

    @MainActor
    private func launch(language: String = "en", region: String = "US", fixture: Bool = false, manageApps: Bool = false,
                        comparisonCity: String? = nil, scheduledVoice: String? = nil) -> XCUIApplication {
        continueAfterFailure = false
        let app = fixture ? XCUIApplication(bundleIdentifier: "tv.miqat.ios.fixture") : XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(\(language))", "-AppleLocale", "\(language)_\(region)"]
        if manageApps { app.launchEnvironment["MIQAT_MANAGE_APPS"] = "1" }
        if let scheduledVoice { app.launchEnvironment["MIQAT_SCHEDULED_VOICE"] = scheduledVoice }
        if let comparisonCity { app.launchEnvironment["MIQAT_REFERENCE_CITY"] = comparisonCity }
        app.launch()
        return app
    }

    @MainActor
    private func checkBackgroundChoices(in app: XCUIApplication, arabic: Bool) {
        let customize = app.descendants(matching: .any)["appearance.customize"].firstMatch
        reveal(customize, in: app)
        tap(customize)
        let theme = app.buttons["appearance.background.theme"]
        reveal(theme, in: app)
        XCTAssertTrue(theme.label.contains(arabic ? "حسب السمة" : "Theme"))
        let form = app.collectionViews.containing(.scrollView, identifier: "appearance.background").firstMatch
        let rail = form.scrollViews["appearance.background"]
        XCTAssertTrue(rail.exists)
        let daylight = app.buttons["appearance.background.daylight"]
        reveal(daylight, in: rail, direction: arabic ? .right : .left)
        XCTAssertTrue(daylight.label.contains(arabic ? "ضوء النهار" : "Daylight"))
        tap(daylight)
        XCTAssertTrue(daylight.isSelected, "Daylight is staged")
        let apply = form.buttons["appearance.apply"]
        let visibleBottom = app.frame.minY + app.frame.height * 0.78
        reveal(apply, in: form, visibleWhen: { apply.frame.maxY < visibleBottom })
        XCTAssertTrue(apply.isHittable && apply.frame.maxY < visibleBottom,
                      "Apply is visible inside the setup form.\n\(app.debugDescription)")
        XCTAssertTrue(apply.isEnabled)
        tap(apply)
        let applied = XCTNSPredicateExpectation(predicate: NSPredicate(format: "enabled == false"), object: apply)
        XCTAssertEqual(XCTWaiter.wait(for: [applied], timeout: 5), .completed,
                       "Applying Daylight clears the draft.\n\(app.debugDescription)")
    }

    @MainActor
    private func finishSetup(in app: XCUIApplication, arabic: Bool = false) {
        XCTAssertTrue(app.navigationBars[arabic ? "مظهرك" : "Your style"].waitForExistence(timeout: 10))
        let finish = app.buttons[arabic ? "ابدأ استخدام ميقات" : "Start using Miqat"]
        reveal(finish, in: app)
        tap(finish)
    }

    @MainActor
    private func tap(_ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(element.waitForExistence(timeout: 10), file: file, line: line)
        element.tap()
    }

    @MainActor
    private func checkClockScreen(in app: XCUIApplication, arabic: Bool) {
        let customize = app.descendants(matching: .any)["appearance.customize"].firstMatch
        let apply = app.buttons["appearance.apply"]
        let rail = app.descendants(matching: .any)["appearance.theme"].firstMatch
        reveal(customize, in: app)
        tap(customize)
        reveal(rail, in: app)
        let themes = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "appearance.theme."))
        guard let selectedTheme = themes.allElementsBoundByIndex.first(where: \.isSelected) else {
            XCTFail("Customize shows the currently selected theme")
            return
        }
        let mihrab = "appearance.theme.mihrab"
        let chooseAurora = selectedTheme.identifier == mihrab
        let candidate = app.buttons[chooseAurora ? "appearance.theme.aurora" : mihrab]
        func revealCandidate() {
            let right = arabic ? chooseAurora : !chooseAurora
            reveal(candidate, in: rail, direction: right ? .right : .left)
            XCTAssertTrue(candidate.isHittable, "Customize offers another built-in theme")
        }
        revealCandidate()
        XCTAssertFalse(candidate.isSelected)
        tap(candidate)
        XCTAssertTrue(candidate.isSelected, "Customize selected the new theme")
        reveal(apply, in: app)
        XCTAssertTrue(apply.isEnabled, "The fixture leaves the selected theme unapplied")
        let originalHeight = clockFaceHeight(in: app, arabic: arabic)

        reveal(rail, in: app, direction: .down)
        revealCandidate()
        XCTAssertTrue(candidate.isSelected, "Clock Back keeps the selected theme")
        reveal(apply, in: app)
        XCTAssertTrue(apply.isEnabled, "Clock Back keeps the unapplied theme")

        let increase = app.buttons["display.size-Increment"]
        let decrease = app.buttons["display.size-Decrement"]
        for _ in 0..<4 { tapClockSize(increase, in: app) }
        XCTAssertGreaterThan(clockFaceHeight(in: app, arabic: arabic), originalHeight,
                             "Clock face grows with Interface size")
        for _ in 0..<4 { tapClockSize(decrease, in: app) }
        XCTAssertEqual(clockFaceHeight(in: app, arabic: arabic), originalHeight, accuracy: 1,
                       "Restoring Interface size restores the Clock face height")
        reveal(apply, in: app, direction: .down)
        XCTAssertTrue(apply.isEnabled, "Changing Interface size keeps the unapplied theme")
    }

    @MainActor
    private func tapClockSize(_ button: XCUIElement, in app: XCUIApplication,
                              file: StaticString = #filePath, line: UInt = #line) {
        reveal(button, in: app, file: file, line: line)
        guard button.isEnabled else {
            XCTFail("Interface size must allow the next step", file: file, line: line)
            return
        }
        button.tap()
    }

    @MainActor
    private func checkUnavailableClock(in app: XCUIApplication, arabic: Bool) {
        tap(app.buttons[arabic ? "الموقع والحساب" : "Location & calculation"])
        let coordinateTitle = arabic ? "إحداثيات مخصّصة" : "Custom coordinates"
        let custom = app.buttons[coordinateTitle]
        let editor = app.navigationBars[coordinateTitle]
        let latitude = app.textFields[arabic ? "خط العرض" : "Latitude"]
        let longitude = app.textFields[arabic ? "خط الطول" : "Longitude"]
        func waitForEditorToDismiss() {
            let dismissed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: editor)
            XCTAssertEqual(XCTWaiter.wait(for: [dismissed], timeout: 10), .completed)
        }

        tap(custom)
        XCTAssertTrue(editor.waitForExistence(timeout: 10))
        for (field, value) in [(latitude, arabic ? "٩٠" : "90"), (longitude, arabic ? "٠" : "0")] {
            replace(field, with: value)
            XCTAssertEqual(field.value as? String, value)
        }
        let apply = editor.buttons[arabic ? "تطبيق" : "Apply"]
        XCTAssertTrue(apply.isEnabled && apply.isHittable, "Polar coordinates can be applied")
        tap(apply)
        waitForEditorToDismiss()

        tap(custom)
        XCTAssertTrue(editor.waitForExistence(timeout: 10))
        XCTAssertEqual(latitude.value as? String, "90.0")
        XCTAssertEqual(longitude.value as? String, "0.0")
        tap(editor.buttons[arabic ? "إلغاء" : "Cancel"])
        waitForEditorToDismiss()

        let confirm = app.buttons["miqat.location.confirm"]
        reveal(confirm, in: app)
        XCTAssertTrue(confirm.isEnabled, "The changed location requires confirmation")
        tap(confirm)
        XCTAssertFalse(confirm.isEnabled, "The saved polar location is confirmed")
        let back = app.navigationBars[arabic ? "الموقع" : "Location"].buttons[arabic ? "الإعدادات" : "Settings"]
        XCTAssertTrue(back.isHittable, "Location Back is visible after the coordinate editor closes")
        tap(back)
        tap(app.buttons[arabic ? "المظهر والعرض" : "Appearance & display"])
        _ = clockFaceHeight(in: app, arabic: arabic, unavailable: true)
    }

    @MainActor
    private func clockFaceHeight(in app: XCUIApplication, arabic: Bool, unavailable: Bool = false) -> CGFloat {
        let clock = app.buttons["display.open-clock"]
        reveal(clock, in: app)
        let title = arabic ? "شاشة الساعة" : "Clock screen"
        XCTAssertEqual(clock.label, title)
        tap(clock)
        let face = app.staticTexts["phone.clock.time"]
        XCTAssertTrue(face.waitForExistence(timeout: 10))
        XCTAssertTrue(face.label.contains(":"))
        let height = face.frame.height
        XCTAssertFalse(app.staticTexts["phone.clock.hijri"].label.isEmpty)
        let next = arabic ? "الصلاة القادمة" : "Next prayer"
        let missing = arabic ? "مواقيت الصلاة غير متاحة لهذا الموقع والتاريخ."
            : "Prayer times unavailable for this location and date."
        let prayer = app.staticTexts.containing(NSPredicate(format: "label BEGINSWITH %@", next)).firstMatch
        reveal(unavailable ? app.staticTexts[missing] : prayer, in: app)
        tap(app.navigationBars[title].buttons.firstMatch)
        return height
    }

    @MainActor
    private func checkHomeLayout(in app: XCUIApplication, arabic: Bool) {
        XCTAssertTrue(app.navigationBars[arabic ? "المظهر والعرض" : "Appearance & display"].waitForExistence(timeout: 10))
        let countdown = app.descendants(matching: .any)["appearance.countdown"].firstMatch
        let hidden = countdown.buttons[arabic ? "مخفي" : "Hidden"]
        let compact = countdown.buttons[arabic ? "في بطاقة التاريخ" : "In date card"]
        reveal(compact, in: app)
        XCTAssertEqual(countdown.buttons.count, 2)
        XCTAssertTrue(compact.isSelected)
        XCTAssertEqual(countdown.label, arabic ? "العد التنازلي للصلاة" : "Prayer countdown")
        tap(hidden)
        XCTAssertTrue(hidden.isSelected)
        XCTAssertFalse(app.descendants(matching: .any)["appearance.position"].exists)
        XCTAssertFalse(app.descendants(matching: .any)["appearance.mihrab-opacity"].exists)
        let information = app.descendants(matching: .any)["appearance.prayers"].firstMatch
        let next = information.buttons[arabic ? "القادمة فقط" : "Next only"]
        reveal(next, in: app)
        XCTAssertEqual(information.label, arabic ? "معلومات الصلاة" : "Prayer information")
        tap(next)
        XCTAssertTrue(next.isSelected)
        tap(app.tabBars.buttons[arabic ? "الصلاة" : "Prayer"])
        let card = app.descendants(matching: .any)["phone.home.date-city"].firstMatch
        XCTAssertGreaterThanOrEqual(card.buttons.count, 2)
        XCTAssertFalse(app.descendants(matching: .any)["phone.home.countdown"].firstMatch.exists)
        XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "miqat.prayer.")).count, 1)
        tap(app.tabBars.buttons[arabic ? "الإعدادات" : "Settings"])
        let reset = app.buttons["appearance.reset"]
        reveal(reset, in: app)
        tap(reset)
        reveal(compact, in: app, direction: .down)
        XCTAssertTrue(compact.isSelected)
    }

    @MainActor
    private func checkAppearanceRotation(in app: XCUIApplication, arabic: Bool) {
        let light = app.descendants(matching: .any)["appearance.lighting"].firstMatch
        XCTAssertTrue(light.waitForExistence(timeout: 10))
        let cycle = app.descendants(matching: .any).matching(identifier: "appearance.cycle").firstMatch
        let minutes = cycle.buttons[arabic ? "كل ١٥ دقيقة" : "Every 15 minutes"]
        reveal(minutes, in: app)
        XCTAssertEqual(cycle.label, arabic ? "تغيير المظهر عشوائيًا" : "Random appearance")
        tap(minutes)
        XCTAssertTrue(minutes.isSelected)
        let off = cycle.buttons[arabic ? "إيقاف" : "Off"]
        tap(off)
        XCTAssertTrue(off.isSelected)
    }

    @MainActor
    private func checkAppearanceHome(in app: XCUIApplication, arabic: Bool) {
        let apply = app.buttons["appearance.apply"]
        let aurora = app.buttons["appearance.preset.aurora"]
        reveal(aurora, in: app)
        let candidate = aurora.isSelected ? app.buttons["appearance.preset.mihrab"] : aurora
        tap(candidate)
        reveal(apply, in: app)
        XCTAssertTrue(apply.isEnabled, "The fixture leaves a draft unapplied")
        let home = app.buttons["appearance.home"]
        reveal(home, in: app)
        XCTAssertEqual(home.label, arabic ? "الرئيسية" : "Home")
        tap(home)
        XCTAssertTrue(app.navigationBars[arabic ? "الصلاة" : "Prayer"].waitForExistence(timeout: 10))
        let prayer = app.tabBars.buttons[arabic ? "الصلاة" : "Prayer"]
        XCTAssertTrue(prayer.isSelected)
        tap(app.tabBars.buttons[arabic ? "الإعدادات" : "Settings"])
        let appearance = app.navigationBars[arabic ? "المظهر والعرض" : "Appearance & display"]
        XCTAssertTrue(appearance.waitForExistence(timeout: 10))
        reveal(apply, in: app, direction: .down)
        XCTAssertFalse(apply.isEnabled, "Home discarded the unapplied draft")
        tap(prayer)
    }

    @MainActor
    private func scheduledAlerts(in app: XCUIApplication, arabic: Bool = false) -> XCUIElement {
        let alerts = app.switches["reminders.enabled"]
        reveal(alerts, in: app)
        XCTAssertEqual(alerts.label, arabic ? "التنبيهات المجدولة" : "Scheduled alerts")
        return alerts
    }

    private enum SwipeDirection {
        case up, down, left, right

        var reversed: Self {
            switch self {
            case .up: .down
            case .down: .up
            case .left: .right
            case .right: .left
            }
        }

        @MainActor
        func swipe(_ surface: XCUIElement) {
            switch self {
            case .up: surface.swipeUp(velocity: .slow)
            case .down: surface.swipeDown(velocity: .slow)
            case .left: surface.swipeLeft(velocity: .slow)
            case .right: surface.swipeRight(velocity: .slow)
            }
        }
    }

    @MainActor
    private func reveal(_ element: XCUIElement, in surface: XCUIElement, direction: SwipeDirection = .up,
                        visibleWhen: () -> Bool = { true }, file: StaticString = #filePath, line: UInt = #line) {
        func visible() -> Bool { element.exists && element.isHittable && visibleWhen() }
        for swipe in [direction, direction.reversed] {
            var previous: [String]?
            var stalledSwipes = 0
            for _ in 0..<20 {
                if visible() { return }
                let snapshot: any XCUIElementSnapshot
                do {
                    snapshot = try surface.snapshot()
                } catch {
                    XCTFail("Cannot inspect the scroll surface: \(error)", file: file, line: line)
                    return
                }
                var anchors: [String] = []
                func collect(_ node: any XCUIElementSnapshot) {
                    if (!node.identifier.isEmpty || !node.label.isEmpty) && snapshot.frame.intersects(node.frame) {
                        anchors.append("\(node.identifier.isEmpty ? node.label : node.identifier) \(node.frame.integral)")
                    }
                    node.children.forEach(collect)
                }
                collect(snapshot)
                stalledSwipes = previous == anchors ? stalledSwipes + 1 : 0
                if stalledSwipes == 3 { break }
                previous = anchors
                swipe.swipe(surface)
            }
        }
        XCTAssertTrue(visible(), "Could not reveal \(element) in \(surface.debugDescription)", file: file, line: line)
    }
}
