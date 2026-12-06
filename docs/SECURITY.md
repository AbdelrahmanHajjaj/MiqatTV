# Privacy and security

## Report a security issue

Use [GitHub private reporting](https://github.com/AbdelrahmanHajjaj/MiqatTV/security).
Include the device model, OS, app version, steps to reproduce and what access the
issue exposes. Keep credentials, Wi-Fi names, addresses and backups out of the report.

## Network and location

Prayer calculation and city search work offline. Miqat uses the internet only to
play radio, run a manual AlAdhan comparison, open the phone's Qibla map, and check
for or download updates. On phones and TVs, the comparison sends AlAdhan the exact
coordinates used for prayer calculations after you choose **Check online**. On
phones these can be detected or manually entered coordinates. Map providers receive
your IP address and the area you view. Background location starts only after you
enable it and Android grants permission. There are no ads or analytics.

TV pairing and control use your home network only while Miqat is open on the TV.
The website has no analytics or live TV connection; its preview saves settings in
your browser.

## TV access

Pairing needs approval with the TV remote, uses a pinned HTTPS identity and gives
each phone a credential you can revoke on the TV. Unconfirmed edits and commands
are not resent after a disconnect. [Pairing protocol](COMPANION-LAN.md)

TV installation uses ADB or LG SSH and verifies downloaded packages. The LG SSH
private key stays in memory. A saved LG passphrase is protected by Android
Keystore and tied to the TV address and approved SSH identity. Older LG TVs may
need legacy RSA/SHA-1 SSH algorithms, and LG's Key Server sends the encrypted key
file over plain HTTP on the local network.

## Phone data

Prayer settings, imported audio and encrypted TV credentials stay on the phone
and are excluded from Android backup and device transfer.
