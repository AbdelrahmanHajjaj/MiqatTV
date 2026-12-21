# Product screenshots

Canonical product screenshots of the Android phone, its TV companion mode, Android
TV and LG webOS, each in English (`-en.png`) and Arabic (`-ar.png`). They are
unmodified captures using sanitized Cairo and demo fixtures, with no real
addresses, credentials, private recordings or pairing QR codes. The website and
releases use this set; see [releasing](../RELEASING.md).

## Sources

| Files | Source |
| --- | --- |
| `phone-home` | PhoneHomeCheck: Cairo Home with the Miqat palette, Miqat signature background and countdown seconds |
| `phone-calendar` | PhoneHomeCheck: Hijri calendar with Arafah selected |
| `phone-fasting` | PhoneFastingCheck: day-before, suhoor and iftar settings |
| `phone-radio` | PhoneRadioCheck: Quran Radio popup with the Cairo fixture station |
| `phone-prayer` | CompanionCheck appearance-review: Fajr alerts and weekday controls |
| `phone-voices` | PhoneLibraryCheck: demonstration audio library with Listen and Remove |
| `phone-location` | PhoneUiCheck: Location settings |
| `phone-qibla` | CompanionCheck appearance-review: offline compass with a precise Cairo fixture while the prayer city is London |
| `phone-widgets` | PhoneJourneyCheck: Circle widget configuration |
| `phone-style` | PhoneJourneyCheck: setup style screens |
| `companion-tvs` | CompanionCheck `phone-tv-tab` journey |
| `companion-remote`, `companion-appearance` | CompanionCheck appearance-review: demo TV remote and Signature layout |
| `android-home` | Android TV Home, 0.9 C2 debug build on a landscape API 37 phone emulator |
| `lg-home` | LG browser test, 0.9 C2 build, with mocked Luna, media and device APIs |

Phone Home and calendar were refreshed with the 0.9 C2 Android debug build using the ordinary day and Arafah fixtures. Remaining phone and companion captures come from an Android API 37 emulator at 1080×2400,
density 420, using Miqat 0.7.9 (code 7009001) except `companion-tvs` and
`phone-voices` (debug 0.5.24, code 40). Android TV captures come from a landscape
API 37 emulator at 1920×1080, density 160; the PNGs include the system
navigation area, which the website frames crop. LG images are 1920×1080 browser
renders. Widget images on the website are the native picker renders in
`companion/android/src/main/res/drawable{,-ar}-nodpi/`.

## Refresh

Use an explicitly selected, task-owned emulator, hide notification icons, then
install matching app and test APKs and run the capture journeys; each restores its
own fixtures:

```sh
adb -s "$PHONE" shell cmd statusbar send-disable-flag notification-icons
adb -s "$PHONE" shell am instrument -w -e suite phone-ui -e capture true tv.miqat.companion.test/tv.miqat.companion.CompanionCheck
adb -s "$PHONE" shell am instrument -w -e suite phone-journey -e capture true tv.miqat.companion.test/tv.miqat.companion.CompanionCheck
adb -s "$PHONE" shell am instrument -w -e suite phone-library -e capture true tv.miqat.companion.test/tv.miqat.companion.CompanionCheck
adb -s "$PHONE" shell am instrument -w -e suite phone-tv-tab -e capture true tv.miqat.companion.test/tv.miqat.companion.CompanionCheck
adb -s "$PHONE" shell am instrument -w -e capture true tv.miqat.companion.test/tv.miqat.companion.CompanionCheck
```

Captures are written to the app's external-files directory. Check portrait
dimensions, clipping, state and private information before copying selected PNGs
here; keep raw captures and logs under ignored `state/`. For LG `--capture` and
native TV checks see [testing](../TESTING.md); for social cards see the
[site guide](../../site/README.md). Record the source and app version here when an
image changes.
