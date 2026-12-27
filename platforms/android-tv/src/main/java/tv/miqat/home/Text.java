// Generated from shared/data/{strings,format-text}.json and Text.java.template by tools/catalogs.mjs. Do not edit.
package tv.miqat.home;

import com.batoulapps.adhan.CalculationParameters;
import com.batoulapps.adhan.Madhab;

import tv.miqat.core.QiblaRules;

/** Native formatter; plain bilingual entries come from shared/data/strings.json. */
final class Text {
    final boolean ar;
    /** Eastern Arabic digits (٠١٢٣). Its own setting; defaults to on in Arabic. */
    final boolean eastern;

    Text(boolean ar, boolean eastern) {
        this.ar = ar;
        this.eastern = eastern;
    }

    String d(String s) {
        if (!eastern) return s;
        // "·" beside Eastern digits reads as a zero (٠); Arabic punctuation takes its own comma instead.
        s = s.replace(" · ", "، ");
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= '0' && c <= '9' ? (char) ('٠' + (c - '0')) : c);
        }
        return b.toString();
    }

    /** The " · " between parts of a line; a comma where "·" would sit beside Eastern digits. */
    String sep() { return d(" · "); }
    String join(String... parts) { return String.join(sep(), parts); }

    /** The arch verse's reference (An-Nisa 4:103), in the screen's digits like every other number. */
    String ref() { return ar ? d("النساء 103") : d("An-Nisa 4:103"); }
    String nextPrayer() { return ar ? "الصلاة القادمة" : "NEXT PRAYER"; }
    String fajrEnds() { return ar ? "ينتهي وقت الفجر" : "FAJR ENDS"; }
    String today() { return ar ? "مواقيت اليوم والقبلة" : "Today & Qibla"; }
    String settings() { return ar ? "الإعدادات" : "Settings"; }
    String settingsFiles() { return ar ? "ملفات الإعدادات" : "Settings files"; }
    String settingsImport() { return ar ? "استيراد الإعدادات" : "Import settings"; }
    String settingsExport() { return ar ? "تصدير الإعدادات" : "Export settings"; }
    String settingsShare() { return ar ? "مشاركة الإعدادات" : "Share settings"; }
    String settingsSelectAll() { return ar ? "تحديد الكل" : "Select all"; }
    String settingsClear() { return ar ? "إلغاء التحديد" : "Clear selection"; }
    String settingsCategory() { return ar ? "الفئة" : "Category"; }
    String settingsOverwrite() { return ar ? "استبدال" : "Overwrite"; }
    String aboutMiqat() { return ar ? "عن ميقات" : "About Miqat"; }
    String aboutVersion() { return ar ? "الإصدار" : "Version"; }
    String aboutDeveloper() { return ar ? "تطوير عبد الرحمن حجاج" : "Developed by Abdelrahman Hajjaj"; }
    String aboutSadaqah() { return ar ? "أسأل الله أن ينفع بميقات ويجعله صدقة جارية." : "I hope Miqat continues to benefit people as a sadaqah jariyah."; }
    String aboutGithub() { return ar ? "الملاحظات عبر GitHub" : "Feedback on GitHub"; }
    String aboutEmail() { return ar ? "الملاحظات عبر البريد الإلكتروني" : "Feedback by email"; }
    String aboutBrowserUnavailable() { return ar ? "لا يوجد متصفح لفتح GitHub" : "No browser available to open GitHub"; }
    String aboutCheckUpdates() { return ar ? "التحقق من التحديثات" : "Check for updates"; }
    String aboutAutoUpdates() { return ar ? "تثبيت التحديثات تلقائيًا" : "Install updates automatically"; }
    String aboutCheckingUpdates() { return ar ? "جارٍ التحقق من التحديثات…" : "Checking for updates…"; }
    String aboutNoUpdate() { return ar ? "لا يوجد إصدار مستقر أحدث." : "No newer stable version is available."; }
    String aboutNewUpdate() { return ar ? "يتوفر تحديث" : "Update available"; }
    String aboutUpdateFailed() { return ar ? "تعذر التحقق من التحديثات. حاول مرة أخرى." : "Couldn’t check for updates. Try again."; }
    String aboutInstallUpdate() { return ar ? "تنزيل وتثبيت" : "Download and install"; }
    String aboutDownloadingUpdate() { return ar ? "جارٍ تنزيل التحديث…" : "Downloading update…"; }
    String aboutPhoneUpdate() { return ar ? "تحديث طلبه هاتفك" : "Update requested from your phone"; }
    String aboutUpToDate() { return ar ? "ميقات محدّث." : "Miqat is up to date."; }
    String aboutVerifyingUpdate() { return ar ? "جارٍ التحقّق من التحديث…" : "Verifying update…"; }
    String aboutChangelog() { return ar ? "سجل التغييرات" : "Changelog"; }
    String aboutCredits() { return ar ? "شكر وتقدير" : "Credits"; }
    String aboutInstallUpdateFailed() { return ar ? "تعذر تنزيل التحديث أو تثبيته. حاول مرة أخرى." : "Couldn’t download or install the update. Try again."; }
    /** The saved city in this language; set by {@link Screen#loadText}. */
    String cityName = "";
    String city() { return cityName; }
    String fav() { return ar ? "المفضلة" : "FAVOURITES"; }
    String addFavourite() { return ar ? "إضافة إلى المفضلة" : "Add to favourites"; }
    String removeFavourite() { return ar ? "إزالة من المفضلة" : "Remove from favourites"; }
    String replaceFavourite() { return ar ? "استبدال تطبيق في المفضلة" : "Replace a favourite"; }
    String replaceWith(String name) { return (ar ? "استبدال بـ " : "REPLACE WITH ") + name; }
    String uninstall() { return ar ? "إلغاء التثبيت" : "Uninstall"; }
    String focusLighting() { return ar ? "إضاءة حسب التطبيق" : "App focus lighting"; }
    String focusLightingHelp() { return ar ? "تتغير إضاءة الخلفية قليلًا حسب التطبيق المحدد" : "Gently tint the background using the selected app's colours"; }
    String hideSystemApps() { return ar ? "إخفاء تطبيقات النظام من كل التطبيقات" : "Hide system apps in All apps"; }
    String hideSystemAppsHelp() { return ar ? "تبقى الوسائط والألعاب ومتجر Play ظاهرة" : "Media apps, games and Play Store stay visible"; }
    String recentApps() { return ar ? "التطبيقات الأخيرة" : "RECENT APPS"; }
    /** Home's tile: the label over the count. */
    String all(int n) { return d(allTitle() + "\n" + n); }
    String ampm(boolean am) { return ar ? (am ? "ص" : "م") : (am ? "AM" : "PM"); }
    String adhanAt() { return ar ? "الأذان" : "Adhan at"; }
    String adhanMuteInput() { return ar ? "كتم صوت HDMI" : "Mute HDMI"; }
    String adhanHideInput() { return ar ? "إخفاء مدخل HDMI" : "Hide HDMI"; }
    String nowTag() { return ar ? "الآن" : "NOW"; }
    String nextTag() { return ar ? "التالية" : "NEXT"; }
    String nextTagSunrise() { return ar ? "التالي" : "NEXT"; }
    String jumuahLabel() { return ar ? "صلاة الجمعة" : "JUMU'AH"; }
    String jumuah() { return ar ? "الجمعة" : "Jumu'ah"; }
    String kahf() { return ar ? "سورة الكهف اليوم" : "Surat Al-Kahf today"; }
    String iftarIn() { return ar ? "الإفطار بعد" : "IFTAR IN"; }
    String iftar() { return ar ? "الإفطار" : "Iftar"; }
    String iftarTag() { return ar ? "الإفطار" : "IFTAR"; }
    String suhoorTag() { return ar ? "الإمساك" : "SUHOOR"; }
    String suhoorEnds(String time) { return d(ar ? "السحور حتى " + time : "Suhoor ends " + time); }
    String comingSoon() { return ar ? "هذه الشاشة قادمة في التحديث التالي" : "This screen comes in the next update"; }

    String open(String app) { return ar ? "فتح " + app : "Open " + app; }
    String network() { return ar ? "إعدادات الشبكة" : "Network settings"; }

    // Screensaver (design/Screensaver.dc.html)
    /**
     * "in 27 min". Arabic counts take their proper forms: دقيقة واحدة، دقيقتين، ٣–١٠ دقائق، ١١+ دقيقة. An hour
     * or more reads as h:mm, as on Prayer day.
     */
    String inMinutes(long minutes, String hoursAndMinutes) {
        if (minutes >= 60) return in(hoursAndMinutes);
        if (!ar) return d("in " + minutes + " min");
        if (minutes <= 1) return "بعد دقيقة واحدة";
        if (minutes == 2) return "بعد دقيقتين";
        return d("بعد " + minutes + (minutes <= 10 ? " دقائق" : " دقيقة"));
    }

    // Reminder and call to prayer (design/Home.dc.html approach/now, design/ApproachVideo.dc.html)
    String apLabel() { return ar ? "اقتربت الصلاة" : "PRAYER APPROACHING"; }
    /** "Asr in 13 minutes". */
    String apTitle(String prayer, long minutes, String hoursAndMinutes) {
        if (!ar && minutes < 60) return d(prayer + " in " + minutes + (minutes == 1 ? " minute" : " minutes"));
        return prayer + " " + inMinutes(minutes, hoursAndMinutes);
    }
    String apSub(CharSequence time) { return d((ar ? "الأذان " : "Adhan at ") + time); }
    String apOk() { return ar ? "حسنًا" : "Got it"; }
    String nowLabel() { return ar ? "حان الآن وقت صلاة" : "IT'S TIME FOR"; }
    String play() { return ar ? "تشغيل الأذان" : "Play adhan"; }
    String stop() { return ar ? "إيقاف الأذان" : "Stop adhan"; }
    String dismiss() { return ar ? "إغلاق" : "Dismiss"; }
    // Radio: Home's pill and card, the screen-off view, the screensaver line and the Settings section.
    String radio() { return ar ? "الإذاعة" : "Radio"; }
    String station(Radio.Station s) { return d(ar ? s.ar : s.en); }
    String stationWhere(Radio.Station s) { return d(ar ? s.whereAr : s.whereEn); }
    /** A station in a list: its name and place, since several are called إذاعة القرآن الكريم. */
    String stationChoice(Radio.Station s) { return s.reciter ? station(s) : station(s) + sep() + stationWhere(s); }
    String stationRow() { return ar ? "المحطة" : "Station"; }
    String[] stationGroups() { return ar ? new String[] {"إذاعات القرآن الكريم", "القرّاء"} : new String[] {"Quran radio stations", "Reciters"}; }
    String radioStatus(int s) {
        switch (s) {
            case Radio.PLAYING: return ar ? "على الهواء" : "On air";
            case Radio.CONNECTING: return ar ? "جارٍ الاتصال…" : "Connecting…";
            case Radio.RETRYING: return ar ? "انقطع البث · نعيد المحاولة" : "Signal lost · retrying";
            case Radio.PAUSED: return ar ? "متوقفة للأذان" : "Paused for the adhan";
            default: return ar ? "متوقفة" : "Off";
        }
    }
    String radioPlay() { return ar ? "تشغيل" : "Play"; }
    String radioStop() { return ar ? "إيقاف" : "Stop"; }
    String screenOff() { return ar ? "إطفاء الشاشة" : "Screen off"; }
    String sectionRadio() { return ar ? "الإذاعة" : "Radio"; }
    String radioRowHelp(Radio.Station s) { return stationWhere(s) + (ar ? " · تحتاج إلى الإنترنت" : " · needs the internet"); }
    String afterAdhanRow() { return ar ? "بعد الأذان" : "After the adhan"; }
    String afterAdhanHelp() { return ar ? "تتوقف الإذاعة أثناء الأذان ثم…" : "The radio pauses for the adhan, then…"; }
    String[] afterAdhanChoices() { return ar ? new String[] {"تُستأنف", "تبقى متوقفة"} : new String[] {"Resumes", "Stays off"}; }
    String radioDarkRow() { return ar ? "إطفاء الشاشة أثناء الاستماع" : "Screen off while listening"; }
    String radioDarkHelp() {
        return d(ar ? "توفير الكهرباء: تنطفئ الشاشة وتستمر الإذاعة · أي زر يعيدها"
                    : "Saves power: the screen goes dark, the radio keeps playing · any key brings it back");
    }
    String[] radioDarkChoices() { return ar ? new String[] {"مع شاشة التوقف", "بعدها بـ 15 د", "أبدًا"} : new String[] {"With screensaver", "15 min later", "Never"}; }

    String testPrayerAlerts() { return ar ? "تجربة التذكير والأذان" : "Test reminders & adhan"; }
    String testPrayerHelp() { return ar ? "معاينة الشريط أو شاشة الأذان بإعداداتك الحالية" : "Preview the banner or adhan screen with your current settings"; }
    String[] testPrayerChoices() { return ar ? new String[] {"شريط التذكير", "شاشة الأذان"} : new String[] {"Reminder banner", "Adhan popup"}; }
    String callCloseRow() { return ar ? "إغلاق شاشة الأذان" : "Close the adhan screen"; }
    String callCloseHelp() { return ar ? "ثم تعود إلى ما كنت تشاهده" : "Then back to what you were watching"; }
    /** In the order of the row's minutes: 0 (after the adhan), 1, 5, 10. */
    String[] callCloseChoices() { return ar ? new String[] {"بعد الأذان", "1 د", "5 د", "10 د"} : new String[] {"After adhan", "1 min", "5 min", "10 min"}; }
    String voiceRow() { return ar ? "صوت الأذان" : "Adhan voice"; }
    String voiceHelp() { return ar ? "لكل الصلوات عدا الفجر · يُسمع عند التنقل في القائمة" : "Every prayer but Fajr · plays as you move through the list"; }
    String fajrVoiceRow() { return ar ? "أذان الفجر" : "Fajr adhan"; }
    String fajrVoiceHelp() { return ar ? "يُفضَّل أذان فيه «الصلاة خير من النوم»" : "Best with “prayer is better than sleep”"; }

    // All apps (design/AllApps.dc.html)
    String allTitle() { return ar ? "كل التطبيقات" : "All apps"; }
    String back() { return ar ? "رجوع" : "Back"; }
    /** "Asr in", followed by the countdown. */
    String chip(String prayer) { return ar ? "" + prayer + " بعد" : "" + prayer + " in"; }
    String favNote(int position) {
        String[] ord = new String[] {"الأول", "الثاني", "الثالث", "الرابع", "الخامس", "السادس", "السابع", "الثامن", "التاسع"};
        return ar ? "في المفضلة · " + ord[position - 1] : d("In favourites · position " + position);
    }
    String notFav() { return ar ? "اضغط مطولًا على OK لوضعه في المفضلة" : "Hold OK to put it in favourites"; }
    String moveEarlier() { return ar ? "تقديمه في المفضلة" : "Move earlier in favourites"; }
    String moveLater() { return ar ? "تأخيره في المفضلة" : "Move later in favourites"; }
    String putInPlaceOf(String app) { return ar ? "ضعه في المفضلة مكان " + app : "Put in favourites instead of " + app; }
    String cancel() { return ar ? "إلغاء" : "Cancel"; }
    String favourite() { return ar ? "مفضل" : "Favourite"; }

    // Prayer day (design/PrayerDay.dc.html)
    String dayTitle() { return ar ? "مواقيت اليوم" : "Today's prayers"; }
    String home() { return ar ? "الرئيسية" : "Home"; }
    String school(Madhab m) {
        if (m == Madhab.HANAFI) return ar ? "العصر: الحنفي" : "Asr: Hanafi";
        return ar ? "العصر: الجمهور (شافعي)" : "Asr: standard (Shafi‘i)";
    }

    String methodName(PrayerMethod m) { return ar ? m.ar : m.en; }

    /** "Fajr angle 19.5° · Isha 17.5°", or Isha as minutes after Maghrib where the method fixes it that way. */
    String methodAngles(PrayerMethod m) {
        CalculationParameters p = m.getParameters();
        String fajr = (ar ? "زاوية الفجر " : "Fajr angle ") + trim(p.fajrAngle) + "°";
        String isha = p.ishaInterval > 0
            ? (ar ? "العشاء بعد المغرب بـ " + p.ishaInterval + " دقيقة" : "Isha " + p.ishaInterval + " min after Maghrib")
            : (ar ? "العشاء " : "Isha ") + trim(p.ishaAngle) + "°";
        return d(fajr + " · " + isha);
    }

    private static String trim(double v) {
        return v == Math.rint(v) ? String.valueOf((int) v) : String.valueOf(v);
    }

    // Settings (design/Settings.dc.html)
    String sectionPrayer() { return ar ? "مواقيت الصلاة" : "Prayer times"; }
    String sectionReminders() { return ar ? "التنبيهات والأذان" : "Reminders & adhan"; }
    String sectionDisplay() { return ar ? "العرض واللغة" : "Display & language"; }
    String sectionNetwork(String ssid) { return ssid == null ? (ar ? "الشبكة" : "Network") : (ar ? "الشبكة · " : "Network · ") + ssid; }
    String sectionDevice() { return ar ? "إعدادات الجهاز" : "Device settings"; }
    String preview() { return ar ? "العصر اليوم بهذه الإعدادات" : "Asr today with these settings"; }
    String location() { return ar ? "الموقع" : "Location"; }
    String country() { return ar ? "الدولة" : "Country"; }
    String region() { return ar ? "المنطقة" : "Region"; }
    /** Location's first step, in the order of Prefs.REGIONS. */
    String[] regions() { return ar ? new String[] {"الدول العربية", "آسيا", "أوروبا", "الأمريكتان", "أفريقيا", "أوقيانوسيا"} : new String[] {"Arab world", "Asia", "Europe", "Americas", "Africa", "Oceania"}; }
    String locationHelp(double lat, double lng) {
        String ns = lat >= 0 ? (ar ? "ش" : "N") : (ar ? "ج" : "S");
        String ew = lng >= 0 ? (ar ? "ق" : "E") : (ar ? "غ" : "W");
        return d(String.format(java.util.Locale.US, "%.2f° %s · %.2f° %s", Math.abs(lat), ns, Math.abs(lng), ew)
            + (ar ? " · يُختار من القائمة" : " · chosen from the list"));
    }
    String place(String city, String country) { return city + (ar ? "، " : ", ") + country; }
    String method() { return ar ? "طريقة الحساب" : "Calculation method"; }
    String cityDefaultMethod() { return ar ? "حسب المدينة" : "City default"; }
    String asrSchool() { return ar ? "مذهب العصر" : "Asr school"; }
    String asrSchoolHelp() { return ar ? "يغيّر وقت العصر فقط" : "Only changes the Asr time"; }
    String[] asrSchools() { return ar ? new String[] {"الجمهور", "الحنفي"} : new String[] {"Standard", "Hanafi"}; }
    String hijriAdjust() { return ar ? "تعديل التاريخ الهجري" : "Hijri date adjustment"; }
    String hijriToday(String date) { return (ar ? "اليوم: " : "Today: ") + date; }
    String days(int n) {
        String sign = n > 0 ? "+" : "";
        if (!ar) return d(sign + n + (Math.abs(n) == 1 ? " day" : " days"));
        return d(sign + n + (Math.abs(n) == 2 ? " يومان" : " يوم"));
    }
    String roomRow() { return roomTitle(); }
    String roomHelp() { return ar ? "لمعرفة القبلة بالنسبة لمكان جلوسك" : "So the Qibla is shown from where you sit"; }
    String notSet() { return ar ? "لم يُحدَّد" : "Not set"; }
    String remind() { return ar ? "التنبيه قبل الصلاة" : "Remind me before prayer"; }
    String remindHelp() { return ar ? "على الرئيسية وفوق الفيديو" : "On Home and over video"; }
    String[] remindChoices() { return ar ? new String[] {"5 د", "10 د", "15 د", "20 د", "30 د", "إيقاف"} : new String[] {"5 min", "10 min", "15 min", "20 min", "30 min", "Off"}; }
    String largeReminderCard() { return ar ? "بطاقة تذكير كبيرة" : "Large reminder card"; }
    String remindVoiceRow() { return ar ? "تذكير صوتي" : "Spoken reminder"; }
    String remindVoiceHelp() { return ar ? "«اقترب موعد صلاة …» مع التذكير" : "Says «اقترب موعد صلاة …» with the reminder"; }
    String announceRow() { return ar ? "إعلان دخول الوقت" : "Announce the time"; }
    String announceHelp() { return ar ? "«حان الآن موعد صلاة …» للصلاة التي أذانها متوقف" : "Says «حان الآن موعد صلاة …» when a prayer's adhan is off"; }
    String adhanRow() { return ar ? "الأذان" : "Adhan"; }
    String adhanHelp() { return ar ? "يُشغَّل عند دخول الوقت · يمكن إيقافه لكل صلاة" : "Plays when the time begins · can be muted per prayer"; }
    String adhanScreen() { return ar ? "شاشة الأذان" : "Adhan screen"; }
    String adhanCircle() { return ar ? "إطار دائري للأذان" : "Circular Adhan frame"; }
    String adhanBackground() { return ar ? "خلفية كاملة لشاشة الأذان" : "Full-screen Adhan background"; }
    String pauseMediaForAdhan() { return ar ? "إيقاف الوسائط الأخرى مؤقتًا عند الأذان" : "Pause other media for Adhan"; }
    String language() { return ar ? "اللغة" : "Language"; }
    String languageHelp() { return ar ? "«التلفاز» يتبع لغة التلفاز" : "“TV” follows the TV's language"; }
    String[] languages() { return ar ? new String[] {"التلفاز", "العربية", "English"} : new String[] {"TV", "العربية", "English"}; }
    String digits() { return ar ? "الأرقام" : "Digits"; }
    String automatic() { return ar ? "تلقائي" : "Automatic"; }
    String clockRow() { return ar ? "الساعة" : "Clock"; }
    String clockHelp() { return ar ? "«التلفاز» يتبع إعداد الوقت في التلفاز" : "“TV” follows the TV's time setting"; }
    String[] clocks() { return ar ? new String[] {"التلفاز", "12 س", "24 س"} : new String[] {"TV", "12 h", "24 h"}; }
    String tvClockFallback() { return ar ? "التلفاز · ١٢ ساعة افتراضيًا" : "TV · 12 h fallback"; }
    String networkRow() { return ar ? "إعدادات الشبكة في التلفاز" : "TV network settings"; }
    String networkHelp() { return ar ? "واي فاي وإيثرنت" : "Wi-Fi and Ethernet"; }
    String deviceRow() { return ar ? "إعدادات التلفاز" : "TV settings"; }
    String deviceHelp() { return ar ? "الصورة والصوت والتطبيقات والنظام" : "Picture, sound, apps and system"; }
    String saved() { return ar ? "✓  تم الحفظ" : "✓  Saved"; }
    String qibla() { return ar ? "القبلة" : "QIBLA"; }
    String north() { return ar ? "الشمال ▲" : "▲ North"; }
    String qiblaHint() { return ar ? "وجّه الشمال على البوصلة نحو الشمال الحقيقي" : "Line up the compass north with true north"; }
    String bellToggle() { return ar ? "تشغيل/إيقاف الأذان لهذه الصلاة" : "Adhan on/off for this prayer"; }
    String bell(boolean on) { return ar ? (on ? "الأذان مفعّل" : "الأذان متوقف") : (on ? "Adhan on" : "Adhan off"); }
    String rowNow() { return ar ? "الآن" : "now"; }
    /** Sunrise is masculine in Arabic (الشروق مضى); the prayers are feminine (الصلاة مضت). */
    String passed(boolean sunrise) { return ar ? (sunrise ? "مضى" : "مضت") : "passed"; }
    String in(String duration) { return d(ar ? "بعد " + duration : "in " + duration); }

    /** "South-east · from Cairo" for a bearing in degrees from true north. */
    String qiblaDirection(double bearing) {
        return octant(bearing) + (ar ? " · من " : " · from ") + city();
    }

    String octant(double bearing) {
        String[] names = ar ? new String[] {"شمال", "شمال شرق", "شرق", "جنوب شرق", "جنوب", "جنوب غرب", "غرب", "شمال غرب"}
                            : new String[] {"North", "North-east", "East", "South-east", "South", "South-west", "West", "North-west"};
        return names[QiblaRules.INSTANCE.bearingOctant(bearing)];
    }

    /**
     * Where the Qibla is for someone facing the TV, from its angle clockwise from straight ahead. Right and left
     * are the viewer's own, so they never mirror with the layout.
     */
    String qiblaRelative(double clockwise) {
        String[] where = ar
            ? new String[] {"أمامك", "أمامك إلى اليمين", "على يمينك", "خلفك إلى اليمين", "خلفك", "خلفك إلى اليسار", "على يسارك", "أمامك إلى اليسار"}
            : new String[] {"ahead of you", "ahead, to your right", "to your right", "behind, to your right", "behind you", "behind, to your left", "to your left", "ahead, to your left"};
        return (ar ? "القبلة " : "Qibla is ") + where[QiblaRules.INSTANCE.bearingOctant(clockwise)];
    }

    /** "North-west · 320°". */
    String bearingLabel(int degrees) { return d(octant(degrees) + " · " + degrees + "°"); }

    String facingLine(int facing) { return (ar ? "تجلس مواجهًا: " : "You face: ") + bearingLabel(facing); }
    String tvMarker() { return ar ? "التلفاز ▲" : "▲ TV"; }
    String roomButton(boolean set) { return ar ? (set ? "تغيير اتجاه الغرفة" : "حدّد اتجاه الغرفة") : (set ? "Change room direction" : "Set room direction"); }
    String roomTitle() { return ar ? "اتجاه الغرفة" : "Room direction"; }
    String roomTip() { return ar ? "قف مواجهًا للتلفاز، وافتح تطبيق البوصلة في هاتفك وأمسكه مستويًا أمامك، ثم اضبط الرقم هنا على ما تقرؤه. يكفي ذلك مرة واحدة ما دام التلفاز في مكانه." : "Stand facing the TV, open the compass app on your phone and hold it flat in front of you, then set the number here to what it reads. Once is enough while the TV stays where it is."; }
    String roomKeys() { return ar ? "◀ ▶  ٥°     ▲ ▼  ٤٥°     OK  حفظ     رجوع  إلغاء" : "◀ ▶  5°     ▲ ▼  45°     OK  Save     Back  Cancel"; }

    /** Fajr, Sunrise, Dhuhr, Asr, Maghrib, Isha. */
    String[] prayerNames() { return ar ? new String[] {"الفجر", "الشروق", "الظهر", "العصر", "المغرب", "العشاء"} : new String[] {"Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"}; }
    /** On Fridays Dhuhr is named Jumu'ah. */
    String[] prayerNamesFor(boolean friday) {
        String[] names = prayerNames();
        if (friday) names[2] = jumuah();
        return names;
    }

    String[] hijriMonths() { return ar ? new String[] {"محرم", "صفر", "ربيع الأول", "ربيع الآخر", "جمادى الأولى", "جمادى الآخرة", "رجب", "شعبان", "رمضان", "شوال", "ذو القعدة", "ذو الحجة"} : new String[] {"Muharram", "Safar", "Rabi' al-Awwal", "Rabi' al-Thani", "Jumada al-Ula", "Jumada al-Akhirah", "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qadah", "Dhu al-Hijjah"}; }

    String hijriSuffix() { return ar ? " هـ" : " AH"; }
    String mihrabOpacity() { return ar ? "عتامة لوحة العد التنازلي" : "Countdown panel opacity"; }
    String mihrabOpacityHelp() { return ar ? "موصى به: 85%" : "Recommended: 85%"; }
    String themeRow() { return ar ? "الألوان" : "Colours"; }
    String lookRow() { return ar ? "فاتح أو داكن" : "Light or dark"; }
    String paletteOwn() { return ar ? "أنشئ ألوانك" : "Make your own"; }
    String paletteAccent() { return ar ? "اللون المميز" : "Accent colour"; }
    String palettePage() { return ar ? "لون الصفحة" : "Page colour"; }
    String[] lookModes() { return ar ? new String[] {"داكن", "فاتح", "تلقائي"} : new String[] {"Dark", "Light", "Automatic"}; }
    String[] accentNames() { return ar ? new String[] {"ذهبي", "خوخي", "وردي", "ليلكي", "أزرق", "أزرق مخضر", "أخضر", "عاجي"} : new String[] {"Gold", "Peach", "Rose", "Lilac", "Blue", "Teal", "Green", "Ivory"}; }
    String[] pageNames() { return ar ? new String[] {"أزرق مخضر", "أزرق", "ليلكي", "وردي", "بني", "أخضر", "رمادي", "أسود"} : new String[] {"Teal", "Blue", "Lilac", "Rose", "Brown", "Green", "Grey", "Black"}; }
    String customizeAppearance() { return ar ? "تخصيص" : "Customize"; }
    String backgroundRow() { return ar ? "الخلفية" : "Background"; }
    String lightingRow() { return ar ? "الإضاءة المحيطية" : "Ambient light"; }
    String appearanceCycle() { return ar ? "تغيير المظهر عشوائيًا" : "Random appearance"; }
    String appearanceCycleHelp() { return ar ? "سمة وخلفية عشوائيتان أثناء عرض الرئيسية" : "Random theme and background while Home is visible"; }
    String[] appearanceCycleChoices() { return ar ? new String[] {"إيقاف", "كل ١٥ دقيقة", "كل ٣٠ دقيقة"} : new String[] {"Off", "Every 15 minutes", "Every 30 minutes"}; }
    String skyMotion() { return ar ? "تلألؤ النجوم" : "Twinkling stars"; }
    String counterclockwise() { return ar ? "حلقة العد التنازلي عكس عقارب الساعة" : "Counterclockwise countdown ring"; }
    String prayerGlow() { return ar ? "توهج مؤشر الصلاة" : "Prayer indicator glow"; }
    String reduceMotion() { return ar ? "تقليل الحركة" : "Reduce motion"; }
    String screensaver() { return ar ? "شاشة التوقف" : "Screensaver"; }
    String saverSystem() { return ar ? "إعدادات شاشة التوقف والصور" : "Screensaver and photo settings"; }
    String homeSettings() { return ar ? "الشاشة الرئيسية الافتراضية" : "Default Home"; }
    String prayerDock() { return ar ? "شريط الصلاة" : "Prayer bar"; }
    String openDock() { return ar ? "فتح شريط الصلاة" : "Open prayer bar"; }
    String quickLabels() { return ar ? "أسماء أزرار الوصول السريع" : "Quick control labels"; }
    String dockPosition() { return ar ? "موضع شريط الصلاة" : "Prayer bar position"; }
    String[] dockPositions() { return ar ? new String[] {"أعلى", "أسفل"} : new String[] {"Top", "Bottom"}; }
    String collapseDock() { return ar ? "طي" : "Collapse"; }
    String dockDisabled() { return ar ? "شريط الصلاة مغلق في الإعدادات" : "Prayer bar is off in Settings"; }
    String[] dockModes() { return ar ? new String[] {"مخفي حتى فتحه", "تبويب صغير", "مغلق"} : new String[] {"Hidden until opened", "Small prayer tab", "Off"}; }
    String[] colourButtons() { return ar ? new String[] {"الأحمر", "الأخضر", "الأصفر", "الأزرق"} : new String[] {"Red", "Green", "Yellow", "Blue"}; }
    String liveTv() { return ar ? "التلفزيون المباشر" : "Live TV"; }
    String inputsTitle() { return ar ? "المداخل" : "Inputs"; }
    String advancedInputs() { return ar ? "المداخل المتقدمة" : "Advanced inputs"; }
    String inputsSystem() { return ar ? "قائمة مداخل التلفزيون" : "TV input menu"; }
    String prayerOffsets() { return ar ? "تعديل مواقيت الصلاة بالدقائق" : "Prayer time offsets"; }
    String prayerOffsetsHelp() { return ar ? "لكل صلاة: السالب أبكر والموجب لاحقًا · يشمل التذكير والأذان" : "Per prayer: minus is earlier, plus is later · includes reminders and adhan"; }
    String offsetMinutes(int n) { return d((n > 0 ? "+" : "") + n + (ar ? " د" : " min")); }
    String offsetCount(int n) { return d(n == 0 ? (ar ? "الكل 0 د" : "All 0 min") : n + (ar ? " معدّلة" : " adjusted")); }
    String remoteButtons() { return ar ? "تخصيص أزرار التحكم" : "Remote buttons"; }
    String pressButton() { return ar ? "اضغط زرًا لتخصيصه" : "Press a button to assign"; }
    String pressButtonHelp() { return ar ? "اضغط زر اختصار في جهاز التحكم ثم اختر التطبيق. أزرار التنقل والصوت والطاقة تبقى كما هي. إذا فتح الزر تطبيقًا آخر، ارجع واختر الزر من القائمة." : "Press a shortcut button on your remote, then choose an app. Navigation, volume and power keep their usual function. If the button opens another app, return and select it from the list."; }
    String buttonPreviewHelp() { return ar ? "على التلفزيون، اضغط زر جهاز التحكم هنا. هذه المعاينة تعرض أزرارًا وتطبيقات تجريبية فقط." : "On your TV, press the remote button here. This preview shows example buttons and apps only."; }
    String enableButtons() { return ar ? "تفعيل خدمة أزرار التحكم" : "Enable the remote button service"; }
    String buttonsFailed() { return ar ? "تعذّر حفظ الأزرار أو استعادتها. حاول مرة أخرى." : "Could not save or restore the buttons. Please try again."; }
    String buttonAppMissing() { return ar ? "هذا التطبيق لم يعد متاحًا. اختر تطبيقًا آخر." : "This app is no longer available. Choose another app."; }
    String buttonNumber(int code) { return (ar ? "زر " : "Button ") + d(String.valueOf(code)); }
    String[] buttonNames() { return ar ? new String[] {"اختصار الإعدادات", "الإعدادات", "التلفزيون", "المعلومات", "الويب"} : new String[] {"Settings shortcut", "Settings", "TV", "Info", "Web"}; }
    String restoreButtons() { return ar ? "استعادة أزرار التلفزيون الأصلية" : "Restore original TV buttons"; }
    String serviceHealth() { return ar ? "خدمة الأذان والتذكير" : "Prayer and reminder service"; }
    String serviceHelp() { return ar ? "إيقاف الخدمة يوقف تنبيهات الصلاة" : "Prayer alerts need this service enabled"; }
    String serviceRunning() { return ar ? "تعمل" : "Running"; }
    String serviceStopped() { return ar ? "متوقفة — فتح الإعدادات" : "Stopped — open settings"; }
    String repairService() { return ar ? "استعادة خدمة الصلاة تلقائيًا" : "Recover prayer service"; }
    String repairHelp() { return ar ? "عند العودة للرئيسية بعد إيقاف التطبيق" : "When Home opens after the app was stopped"; }
    String systemUnavailable() { return ar ? "هذه الصفحة غير متاحة على التلفزيون" : "This settings page is unavailable on this TV"; }
    String applyAppearance() { return ar ? "تطبيق السمة" : "Apply theme"; }
    String appearancePresets() { return ar ? "السمات" : "Themes"; }
    String appearanceDraftHelp() { return ar ? "معاينة السمة والخلفية" : "Theme and background preview"; }
    String appearancePreview() { return ar ? "معاينة الرئيسية" : "Home preview"; }
    String sectionAppearance() { return ar ? "الرئيسية والمظهر" : "Home & appearance"; }
    String[] themeNames() { return ar ? new String[] {"ميقات", "الشفق القطبي", "جمر", "تلال الشاي", "بحيرة القمر", "وردي", "الساحل الذهبي", "أمطار موسمية", "زجاج", "صقيع", "سينما", "كربون", "نيون", "مخطط", "إشارة", "أركيد", "قمم الغسق", "واحة", "نحاس أصفر", "فسيفساء", "مخصصة"} : new String[] {"Miqat", "Aurora sky", "Ember", "Tea hills", "Moon lake", "Rose", "Golden coast", "Monsoon", "Glass", "Frost", "Cinema", "Carbon", "Neon", "Blueprint", "Signal", "Arcade", "Dusk peaks", "Oasis", "Brass", "Mosaic", "Custom"}; }
    String paletteColour() { return ar ? "اللون" : "Colour"; }
    String paletteRed() { return ar ? "أحمر" : "Red"; }
    String paletteGreen() { return ar ? "أخضر" : "Green"; }
    String paletteBlue() { return ar ? "أزرق" : "Blue"; }
    String homeLayout() { return ar ? "تخطيط الرئيسية" : "Home layout"; }
    String homeCountdown() { return ar ? "العد التنازلي للصلاة" : "Prayer countdown"; }
    String[] homeCountdowns() { return ar ? new String[] {"كامل", "شريط مدمج", "مخفي"} : new String[] {"Full", "Compact bar", "Hidden"}; }
    String homePosition() { return ar ? "موضع العد التنازلي" : "Countdown position"; }
    String[] homeSides() { return ar ? new String[] {"تلقائي", "يسار", "يمين"} : new String[] {"Auto", "Left", "Right"}; }
    String[] homeBars() { return ar ? new String[] {"أعلى", "أسفل"} : new String[] {"Top", "Bottom"}; }
    String homePrayers() { return ar ? "معلومات الصلاة" : "Prayer information"; }
    String[] homePrayerModes() { return ar ? new String[] {"جميع المواقيت", "الحالية فقط", "القادمة فقط", "الحالية والقادمة", "مخفية"} : new String[] {"All times", "Current only", "Next only", "Current and next", "Hidden"}; }
    String homeReset() { return ar ? "استعادة التخطيط الافتراضي" : "Reset layout to default"; }
    String homeHelp() { return ar ? "اختر التخطيط والمظهر. تُحفظ التغييرات فورًا." : "Choose your layout and style. Changes save immediately."; }
    String homeFavourites() { return ar ? "تخطيط التطبيقات" : "App layout"; }
    String noCurrentPrayer() { return ar ? "لا توجد صلاة حالية" : "No current prayer"; }
    String[] homeLayouts() { return ar ? new String[] {"تلقائي", "كلاسيكي — صف واحد"} : new String[] {"Automatic", "Classic — one row"}; }
    String[] backgroundNames() { return ar ? new String[] {"حسب السمة", "شبكة هندسية", "سادة", "بانوراما", "ضوء النهار", "جبال", "كثبان", "هالة", "سماء الليل", "أقواس كاملة", "نجوم ثمانية", "نسيج هندسي", "زخرفة نباتية", "بلاط معيّن", "وريدات", "فسيفساء سداسية", "خطوط منسابة", "قمم الغسق", "الساحل الذهبي", "بحيرة القمر", "الشفق القطبي", "تلال الشاي", "أمطار موسمية", "بصمة ميقات", "هدوء ميقات"} : new String[] {"Theme", "Geometric lattice", "Solid", "Panorama", "Daylight", "Mountains", "Dunes", "Halo", "Night sky", "Whole arches", "Eight-point stars", "Woven lattice", "Botanical scroll", "Diamond tiles", "Floral rosettes", "Hexagon mosaic", "Flowing lines", "Dusk peaks", "Golden coast", "Moon lake", "Aurora sky", "Tea hills", "Monsoon", "Miqat signature", "Miqat quiet"}; }
    String[] buttonActions() { return ar ? new String[] {"الأصلي", "الرئيسية", "التطبيقات", "المداخل", "الإعدادات", "شريط الصلاة"} : new String[] {"Original", "Home", "All apps", "Inputs", "Settings", "Prayer bar"}; }
    String timeZone() { return ar ? "التوقيت" : "Time zone"; }
    String systemTimeZone() { return ar ? "توقيت التلفاز" : "TV time zone"; }
    String scheduledAlerts() { return ar ? "التنبيهات المجدولة" : "Scheduled alerts"; }
    String appVolume() { return ar ? "مستوى صوت الأذان" : "Adhan volume"; }
    String perPrayerAdhan() { return ar ? "أذان كل صلاة" : "Per-prayer adhan switches"; }
    String dockAutoHide() { return ar ? "إخفاء الشريط تلقائيًا" : "Hide prayer bar after"; }
    String[] dockAutoHideChoices() { return ar ? new String[] {"يدويًا", "10 ث", "20 ث", "30 ث"} : new String[] {"Manual", "10 sec", "20 sec", "30 sec"}; }
    String clockScreen() { return ar ? "شاشة الساعة" : "Clock screen"; }
    String tvApps() { return ar ? "تطبيقات التلفاز" : "TV apps"; }
    String startupLauncher() { return ar ? "فتح المشغل عند تشغيل التلفاز" : "Open launcher after TV starts"; }
    String startupShowInput() { return ar ? "عرض مدخل عند التشغيل" : "Show input at startup"; }
    String startupInput() { return ar ? "مدخل بدء التشغيل" : "Startup input"; }
    String exitToInput() { return ar ? "الخروج للمدخل الأصلي" : "Exit to native input"; }
    String testPrayer() { return ar ? "الصلاة المستخدمة للاختبار" : "Test prayer"; }
    String testBanner() { return ar ? "اختبار لافتة التذكير" : "Test reminder banner"; }
    String testCard() { return ar ? "اختبار بطاقة التذكير" : "Test reminder card"; }
    String testAdhanShort() { return ar ? "اختبار الأذان لمدة ١٢ ثانية" : "Test adhan for 12 seconds"; }
    String testAdhanFull() { return ar ? "تشغيل الأذان كاملًا" : "Play full adhan"; }
    String testSpoken() { return ar ? "اختبار التذكير الصوتي" : "Test spoken reminder"; }
    String testAnnouncement() { return ar ? "اختبار إعلان وقت الصلاة" : "Test prayer-time announcement"; }
    String testBackground() { return ar ? "اختبار خدمة الخلفية بعد ٣٠ ثانية" : "Test background service in 30 seconds"; }
    String cancelTest() { return ar ? "إلغاء الاختبار المؤجل" : "Cancel scheduled test"; }
    String testScheduled() { return ar ? "الأذان التجريبي بعد ٣٠ ثانية" : "Test adhan in 30 seconds"; }
    String testCancelled() { return ar ? "أُلغي الاختبار" : "Test cancelled"; }
    String testServiceUnavailable() { return ar ? "خدمة أزرار الريموت غير متاحة" : "Remote buttons service unavailable"; }
    String testAudioUnavailable() { return ar ? "تعذّر تشغيل الصوت" : "Audio unavailable"; }
    String testBannerUnavailable() { return ar ? "لافتة التذكير غير متاحة الآن" : "Reminder banner unavailable now"; }
    String resetOffsets() { return ar ? "إعادة الدقائق إلى الصفر" : "Reset adjustments"; }
    String checkOnline() { return ar ? "مقارنة المواقيت عبر الإنترنت" : "Check online"; }
    String onlineHelp() { return ar ? "مقارنة مع AlAdhan دون تغيير المواقيت أو التنبيهات المحسوبة." : "Compare with AlAdhan without changing calculated times or reminders."; }
    String onlineLoading() { return ar ? "جارٍ التحقق من AlAdhan…" : "Checking AlAdhan…"; }
    String onlineUnavailable() { return ar ? "تعذرت المقارنة عبر الإنترنت. حاول مرة أخرى لاحقًا." : "Online check unavailable. Try again later."; }
    String onlineCalculated() { return ar ? "الحساب المحلي" : "Calculated"; }
    String onlineReference() { return ar ? "AlAdhan" : "AlAdhan"; }
    String onlineDifference() { return ar ? "الفارق بالدقائق (AlAdhan − الحساب)" : "AlAdhan − calculated (min)"; }
    String uiSize() { return ar ? "حجم الواجهة" : "Interface size"; }
    String uiSizeHelp() { return ar ? "كل الشاشات وشريط الصلاة" : "All screens and the prayer bar"; }
    String companionPhones() { return ar ? "الهواتف المقترنة" : "Paired phones"; }
    String pairPhone() { return ar ? "إقران هاتف" : "Pair phone"; }
    String approvePhone() { return ar ? "السماح للهاتف" : "Approve phone"; }
    String rejectPhone() { return ar ? "رفض الهاتف" : "Reject phone"; }
    String revokePhone() { return ar ? "إلغاء الوصول" : "Revoke access"; }
    String pairingLoading() { return ar ? "جارٍ تجهيز الاتصال الآمن…" : "Preparing secure connection…"; }
    String pairingUnavailable() { return ar ? "الاتصال الآمن غير متاح على هذا التلفاز" : "Secure connection unavailable on this TV"; }
    String pairingNetwork() { return ar ? "وصّل الهاتف والتلفاز بالشبكة المنزلية نفسها" : "Connect phone and TV to the same home network"; }
    String pairingScan() { return ar ? "امسح الرمز من تطبيق الهاتف" : "Scan with the phone companion"; }
    String pairingConfirm() { return ar ? "تحقّق من تطابق الرمز على الهاتف ثم وافق بريموت التلفاز" : "Check the code matches the phone, then approve with the TV remote"; }
    String pairingWaiting() { return ar ? "بانتظار إكمال الهاتف للإقران…" : "Waiting for the phone to complete pairing…"; }
    String pairingExpired() { return ar ? "انتهت صلاحية الرمز" : "Pairing code expired"; }
    String pairingEmpty() { return ar ? "لا توجد هواتف مقترنة" : "No paired phones"; }
    String pairProtocolUpdate() { return ar ? "حدّث ميقات على تلفازك" : "Update Miqat on your TV"; }
    String pairPhoneProtocolUpdate() { return ar ? "حدّث ميقات على هاتفك" : "Update Miqat on your phone"; }
    String pairingForeground() { return ar ? "يبقى الاتصال متاحاً أثناء فتح التطبيق" : "Connection is available while the app is open"; }
    String pairingFailed() { return ar ? "تعذّر حفظ التغيير. حاول مجدداً." : "Could not save the change. Try again."; }
    String onlineAdvisory() { return ar ? "مقارنة استرشادية. الحساب المحلي يتضمن تعديلاتك المحفوظة؛ مواقيت AlAdhan لا تتضمنها. قد يختلف التقريب أو العرف المحلي." : "Advisory comparison. Calculated times include your saved offsets; AlAdhan values do not. Rounding and local conventions may differ."; }
    String onlineContext(String place, PrayerMethod method, Madhab school, String date, String zone) {
        return place + sep() + methodName(method) + sep() + school(school) + sep() + d(date) + sep() + zone;
    }
}
