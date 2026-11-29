# Guided Android TV cleanup

Approved 29 November 2026. Ship the same cleanup decisions and recovery actions
on Android and iPhone. Keep Android 8 as the minimum.

1. Finish setup with **Do this later** or open one review. Lead with
   recommendations for the exact firmware. Explain purpose and effects in
   English and Arabic. Keep other apps collapsed and leave them unselected.
   With no match, leave every choice unselected and offer **Choose apps manually**
   alongside deferring. Show reviewed app purpose and likely impact before the
   user selects it. When an app has no reviewed explanation, state that plainly.
2. Add **Manage TV apps** under a paired Android TV. Reuse the authorized
   debugging connection or show how to reconnect to that TV. Keep installation,
   personalization and companion pairing out of this entry.
3. Read installed, enabled and disabled packages and reconcile cleanup history.
   Display On, Turned off by Miqat, Already off, and Couldn't check. Report
   protections and effects where known. Revalidate safety before changing apps.
4. Keep individual restore and undo of the latest cleanup separate from
   restoring the TV's original setup. Write recovery intent before disabling an
   app. Verify package state after each operation and preserve unrelated state
   through partial changes, interrupted connections and older backups.
5. Confirm the selected apps before applying. Give each a verified outcome or
   an actionable explanation of why it could not be changed or checked. Offer
   restore from the result.
6. Verify exact and unknown firmware, skip and return, selective and batch
   restore, stale history, disconnection, localization and accessibility.
   Exercise emulator fixtures before physical TV checks. Keep private evidence
   in ignored state and verified results in [EVIDENCE.md](EVIDENCE.md).

The targeted Android check is `CompanionCheck` with `-e suite guided-tv-cleanup`.
Use disposable phone and Android 8 TV emulators with Miqat selected as Home on
the TV. Install `org.miqat.fixture.optional` and `org.miqat.fixture.input` on
the TV. Give only the input fixture a registered Android TV input service. On
the phone emulator, reverse TCP port 15555 to the TV emulator's host ADB port.
The check verifies the TV before making changes. The iPhone fake-TV check runs
in the iOS development workflow under **Check TV packages and installation
sequences**.
