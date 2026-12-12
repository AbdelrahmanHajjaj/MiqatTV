# Companion LAN protocol

How the phone pairs with and controls a TV on the home network. Setup steps are in
the [companion guide](../companion/README.md). Limits (port 45761, 5-minute pairing
window, 16 phones, body and timeout bounds) are in
[`companion/protocol/lan.json`](../companion/protocol/lan.json).

## Trust and lifecycle

- Same household LAN only: no accounts, cloud, Bluetooth, Wi-Fi Direct or ADB.
  Only private numeric IPv4 addresses are accepted.
- HTTPS with TLS 1.2 or later and a unique TV-generated key. The QR code carries
  the certificate's SHA-256 pin. The phone first fetches the certificate with a
  handshake-only trust manager that accepts only that pin and checks validity and
  the self-signature; no HTTP data is sent. Later requests use the certificate as
  a request-scoped trust anchor and also check the pin. Global trust is never changed.
- Scanning the QR code alone grants nothing. The TV shows the phone's name and a
  verification code, and the user approves with the physical remote. Approval and
  revocation exist only in the TV UI, not over the network.
- Each phone gets its own random credential, stored securely on the phone. The TV
  stores only credential hashes and public phone metadata. Revocation applies on the next request.
- The TV rejects oversized or malformed requests, unknown fields, redirects,
  requests with an `Origin` header and unauthenticated settings calls. Credentials
  and QR secrets are never logged.
- Reconnecting to a known address only reads identity and status. Rescanning the
  same pinned TV can repair a changed address. Both phones verify the saved TV's
  identity before allowing a paired update. If verification fails, scan the QR
  code on the intended TV to reconnect. After enabling Android TV debugging, reopen
  Miqat on the TV before continuing setup on the phone. For first-time wireless
  pairing, enter the port and code on the phone while the TV displays them.
  After pairing, reopen Miqat on the TV and select Connect on the phone. On LG,
  enter the Developer Mode passphrase on the phone, reopen Miqat on the TV, then
  select Connect to TV on the phone. The phone verifies the selected TV again
  before installation.
- The server runs only while Miqat is in the foreground on the TV: Android through
  the activity lifecycle, LG through a foreground app subscription.

## Pairing

1. The TV opens a pairing window and shows a QR code with endpoint, pin and a
   one-time token. Closing or expiring the window invalidates pending requests.
2. The phone validates the QR code, connects to the pinned certificate and sends
   its name and a random nonce. The TV allows one pending request. Rotating an
   Android phone keeps the current request and nonce.
3. Both show the same short code; the TV remote approves or rejects.
4. The approved phone fetches its credential, then acknowledges completion, which
   ends the exchange.

If the TV saved the grant but its final reply was lost, the phone can confirm
the saved credential with an authenticated identity read. This also recovers an
interrupted pairing with a protocol 1 TV after the phone updates. On refusal,
the phone keeps the pending record. Sending a grant completion requires a known
current-protocol pairing.

## Protocol version

The companion protocol is independent of the app release. A phone update keeps
saved TV identities and credentials. The phone authenticates to the paired TV and
reads `GET /v1/info` to determine the wire version.

Current phones and TVs use protocol 2. Requests advertise `Miqat-Protocol: 2`.
Authorized replies include the TV's version in the same header. Discovery uses
`GET /v1/info`, `GET /v1/settings` and `GET /v1/remote`. Pairing uses `/v2/pair`,
`/v2/pair-status` and `/v2/pair-complete`. Current writes use `/v2/settings`
and `/v2/command`. Android TV accepts recordings at `/v2/adhan-default` and
`/v2/adhan-fajr`.

For an already paired protocol 1 TV, the complete authenticated identity reply
must declare protocol 1 and match the saved TV platform. Older TVs omit the
version header. The phone can then read `GET /v1/remote` and send an advertised,
recognized action to `POST /v1/command`. An unsuccessful command is never
replayed on a different protocol. Settings sync and recording uploads require
protocol 2.

An authenticated incompatible request receives HTTP 409 with
`{"error":"protocol-mismatch"}`. The phone shows which device needs an update.
Open the saved TV's update action to use the Android debugging or LG Developer
Mode installation flow. Those flows require their own TV authorization. Fresh
pairing uses the current QR format. If the TV refuses the credential, the iPhone
stops recording uploads and clears cached remote controls.

After reinstalling Miqat on an Android TV, pair it again in the usual way.
If the saved installation record conflicts with that pairing, the Android phone
confirms the new grant. Over the approved debugging connection it asks the
installed app whether its public certificate matches the pairing QR. The TV
answers yes or no. The phone replaces a previous pairing's installation record
only if the user selected it for repair, it is no longer among the saved TVs,
and the new grant is still valid. Scanning another saved TV keeps both records.
The setup provider continues to report API 2 from its info endpoint so existing
iPhones can personalize the TV. The APK declares support for the protected
identity check separately.

Miqat 0.7.20 for Android saved the TV's address, debugging port and serial.
Two TVs can share a serial or use the same address at different times. The phone
keeps those historical records and can save a separate update connection for
each verified pairing. Each paired Android update connection checks the
installed app's identity, including when the address is unchanged or the TV
supplies no debugging serial. Back from update setup returns to the selected TV,
package source and release channel.

A protocol-1 Android TV cannot answer the protected identity check. After a phone
upgrade from 0.7.20, the first update can therefore require confirmation on the TV
even if its address stayed the same. The Android phone offers a manual update
after reading the selected APK's package identity,
version and pairing-confirmation capability. The phone keeps a private copy for
the document picker and verifies its SHA-256 when resuming. For a production release the TV can check for an
update in About if that option is available. The phone can also save the selected
APK to local storage, including USB. Open it on the TV and confirm installation
in Android. Reopen Miqat on the TV and select **Check installed update** on the
phone. If Miqat is still starting or the connection drops, retry from the same
screen. The phone keeps the selected APK. It looks up the TV's current wireless
debugging port and verifies the selected version, pairing and installation
before linking the record. The remote remains available during this process.

On iPhone, a saved debugging address can help reconnect. A paired Android TV
update saves its own connection after the installed app confirms the selected
TV’s certificate. The iPhone checks that identity again before sending the APK.
Older address records and other TVs’ pairings are preserved. If a protocol-1
TV lacks the identity check, update Miqat through the TV’s app store or through
Settings → About when the updater is available. Reopen Miqat on the TV and
reconnect from the iPhone. The iPhone cannot verify the selected TV’s installed
version or the required APK capability for a USB handoff in this case.

## QR schema 4

`MIQ4:` followed by 108 Base45 alphanumeric characters contains a 72-byte frame.
It holds schema byte `4`, four IPv4 octets, a two-byte big-endian port, the
32-byte certificate pin, the 32-byte pairing token and one protocol version byte.
The scanner rejects wrong lengths, alphabets, overflowing groups and zero ports.
It checks the address before network I/O. If a paired TV changes address, the
phone can use its older QR code to find the saved certificate pin. It saves the
new address only after the TV authenticates the existing phone credential and
confirms the saved TV platform. A new pairing requires protocol 2.
[Base45](https://www.rfc-editor.org/rfc/rfc9285.html) encodes the frame.

Both TVs render the code with error correction H, a 49×49 module symbol, a
five-module quiet zone and the Miqat centre mark, coloured from the active theme.
Geometry and contrast thresholds are in
[`shared/design/assets/qr-style.json`](../shared/design/assets/qr-style.json).
Styling never changes the encoded bits.

## Settings

`GET /v1/settings` returns current values, supported controls and choices, and
the TV locale, using the semantic IDs from the UI contract. An edit carries its
original baseline and explicit changes; the TV validates and applies them through
its normal rules (including city defaults) and returns the actual values.
Unrelated settings are preserved. Writes that would discard an open local editor
draft are rejected. LG local saves merge against their baseline so they cannot
overwrite a newer phone edit.

LG settings snapshots may include a top-level `systemClock` field with `"12"` or
`"24"` after the TV reports its resolved format. The preview uses this field when
the saved `display.clock` choice is `system`. If the field is unavailable or
invalid, the preview uses 24-hour time. Edits still use `display.clock` and its
saved choice.

When LG offers Custom, the phone can select the palette saved on the TV. While
Custom is selected, LG includes the validated colors as a top-level
`customPalette` object for the phone preview. The saved theme choice stays in
`values` as `appearance.theme`, and palette edits stay on the TV.

Failures keep the phone's draft. After an uncertain write, the phone re-reads the
TV before another edit and never replays blindly.

**Sync settings** sends the selected shared settings. Syncing a city alone also
sends the TV's current method choice and Asr school. A fixed method stays fixed
and City default follows the new city's recommendation. Calculation sync sends
the phone's method choice, including City default when selected.

Android TV can accept custom Adhan audio: one fixed-length upload per request to
the general or Fajr slot. The phone is authorized before the body is read, and the
slot is replaced only after validation while Miqat is in the foreground. Uploads
are never retried automatically.

## Remote commands

`GET /v1/remote` returns the offered actions, discovered inputs and media state.
`POST /v2/command` accepts only `{id,value}` with an ID from `lan.json`
(`device.home`, `device.inputs`, `device.exit-input`, `radio.play`, `radio.stop`,
`tests.adhan-short`, `tests.cancel`). It cannot approve pairing or run OS commands
or arbitrary intents.

Each tap is sent once and never replayed after reconnecting; the phone re-reads
remote state first. Stop cancels only the companion Adhan preview, not scheduled
alerts. "Accepted" means the TV accepted the action; playback state comes from
later reads. LG requires an acknowledgement from its current foreground session.
Opening another Android TV input can background Miqat and end the connection.

## LG runtime

LG's service runs on Node 0.10.25, which has no ECDH ciphers. Where the runtime
supports modern TLS the server uses ECDHE with AES-GCM. Otherwise it uses
TLS 1.2 RSA with AES-128-GCM, with SSL and TLS below 1.2 disabled. Static RSA has
no forward secrecy: a later key compromise can expose recorded sessions, so revoke
phones you no longer use. If neither mode is available the TV stays standalone;
there is no plaintext, RC4, CBC or unverified fallback.

Forge 1.4.3 creates and validates certificates using OS randomness; Node handles
TLS. QR encoding uses qrcode-generator 2.0.4. Identity and trust files are kept
apart from launcher settings, in owned directories without symlinks, with atomic
writes. See [third-party notices](THIRD-PARTY.md).
