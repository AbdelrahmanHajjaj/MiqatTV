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
| `phone-radio` | PhoneRadioCheck: Quran Radio popup with a loopback station stream |
| `phone-prayer` | CompanionCheck appearance-review: Fajr alerts and weekday controls |
| `phone-voices` | PhoneUiCheck: Adhan voice picker with search and playback previews |
| `phone-location` | PhoneUiCheck: Location settings |
| `phone-qibla` | CompanionCheck appearance-review: offline compass with a precise Cairo fixture while the prayer city is London |
| `phone-widgets` | PhoneJourneyCheck: Circle widget configuration |
| `phone-style` | PhoneJourneyCheck: setup style screens |
| `companion-tvs` | CompanionCheck default suite with demo TVs |
| `companion-remote`, `companion-appearance` | CompanionCheck appearance-review: demo TV remote and Signature layout |
| `android-home` | Android TV Home, 0.9 C2 debug build on a landscape API 37 phone emulator |
| `lg-home` | LG browser test, 0.9 C2 build, with mocked Luna, media and device APIs |

The 0.9 Home and Settings refresh uses unmodified Android API 37 emulator
captures. The phone and TV companion screens use the phone debug build at
1080×2400, density 420. Android TV uses the launcher debug build on a landscape
phone emulator at 1920×1080, density 160. The website frames crop its system
navigation area. The two additional Android TV Radio and Settings captures
live in `site/src/assets/`. The LG images use the 0.9 Signature Home in the
1920×1080 browser simulation with mocked device APIs. Widget images on the
website are the native picker renders in
`companion/android/src/main/res/drawable{,-ar}-nodpi/`.

## Refresh

Use an explicitly selected, task-owned emulator, hide notification icons, then
install matching app and test APKs. Use a muted emulator with notifications
enabled for the radio fixture. Enable precise and mock location on the test
emulator for the offline compass fixture. Capture the default companion suite last
so its demo settings do not change the appearance preview.

```sh
adb -s "$PHONE" shell cmd statusbar send-disable-flag notification-icons
adb -s "$PHONE" shell am instrument -w -e suite phone-ui -e capture true tv.miqat.companion.test/tv.miqat.companion.CompanionCheck
adb -s "$PHONE" shell am instrument -w -e suite phone-journey -e capture true tv.miqat.companion.test/tv.miqat.companion.CompanionCheck
adb -s "$PHONE" shell am instrument -w -e suite phone-fasting -e capture true tv.miqat.companion.test/tv.miqat.companion.CompanionCheck
adb -s "$PHONE" shell am instrument -w -e suite phone-radio -e capture true tv.miqat.companion.test/tv.miqat.companion.CompanionCheck
adb -s "$PHONE" shell am instrument -w -e suite appearance-review -e capture true tv.miqat.companion.test/tv.miqat.companion.CompanionCheck
adb -s "$PHONE" shell am instrument -w -e capture true tv.miqat.companion.test/tv.miqat.companion.CompanionCheck
```

Captures are written to the app's external-files directory. Check portrait
dimensions, clipping, state and private information before copying selected PNGs
here; keep raw captures and logs under ignored `state/`. For LG `--capture` and
native TV checks see [testing](../TESTING.md); for social cards see the
[site guide](../../site/README.md). Record the source and app version here when an
image changes.
