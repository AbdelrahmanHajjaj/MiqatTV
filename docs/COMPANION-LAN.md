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
  same pinned TV can repair a changed address.
- The server runs only while Miqat is in the foreground on the TV: Android through
  the activity lifecycle and Miqat's screensaver, LG through a foreground app subscription.
  During an update a phone asked for, Android TV also stays reachable behind
  Android's approval screen, for five minutes at most.

## Pairing

1. The TV opens a pairing window and shows a QR code with endpoint, pin and a
   one-time token. Closing or expiring the window invalidates pending requests.
2. The phone validates the QR code, connects to the pinned certificate and sends
   its name and a random nonce. The TV allows one pending request.
3. Both show the same short code; the TV remote approves or rejects.
4. The approved phone fetches its credential, then acknowledges completion, which
   ends the exchange.

Protocol 2 keeps the v1 GET paths below and changes every POST prefix to `/v2/`.
New pairing, sync and uploads require matching versions. Only a matching 403 can trigger pending grant completion.

Endpoints: `/v1/info`, `/v1/pair`, `/v1/pair-status`, `/v1/pair-complete`,
`/v1/settings`, `/v1/remote`, `/v1/command`, and on Android TV only
`/v1/adhan-default` and `/v1/adhan-fajr`. A sideloaded Android TV advertises
`about.check-updates` (Production) and `about.update-staging` through the
authenticated remote. Both accept an empty value only. The TV opens About and
updates itself at once using its own release source, version and signature
checks, after any Adhan or radio that is playing. The phone cannot supply an APK
or URL. `/v1/remote` on Android TV adds `update` with the `installed` version
code, a `state` (`idle`, `checking`, `waiting`, `downloading`, `verifying`,
`installing`, `approval`, `current`, `cancelled` or `failed`) and a `percent`, or
-1 when unknown. Miqat 0.9.1 and earlier offer only `about.check-updates`, which
waits until Miqat is off screen. The automatic update setting is unchanged.

Both TVs report their version in authenticated identity JSON and send `Miqat-Protocol` on success, 403 and 409.
Headerless v1 means version 1. Writes use the declared version in their route. An authenticated upload while a recording is in progress returns `busy`.
After validation and authorization, a protocol mismatch returns HTTP 409, the TV's version header and `{"error":"protocol-mismatch"}` without changing grants or settings.

## QR schema 3

`MIQ3:` followed by 107 Base45 characters (QR alphanumeric mode). The decoded
71-byte frame is: schema byte `3`, four IPv4 octets, a two-byte big-endian port,
the 32-byte certificate pin and the 32-byte pairing token. Wrong lengths,
alphabets, overflowing groups and zero ports are rejected, and normal address
checks run before any network I/O. JSON schemas 1 and 2 with type
`miqat-tv-pair` are still accepted. [Base45](https://www.rfc-editor.org/rfc/rfc9285.html)
is an encoding, not encryption.

## QR schema 4

Both TVs emit `MIQ4:` and 108 Base45 characters. The 72-byte frame uses schema byte `4`
and appends the protocol byte (2–255) to the layout above. Older codes allow saved v1 TV repair.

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

Failures keep the phone's draft. After an uncertain write, the phone re-reads the
TV before another edit and never replays blindly.

**Sync settings** sends the selected shared settings. Syncing a city alone also
sends the TV's current method and Asr school, carrying any fixed method and the
Asr school into the new city. Android TV reports the stored
method and digits, including `city-default` and `auto`. Changing only the city
preserves the method choice and Asr school. City default follows the new city's
recommendation. An explicit method applies even if it matches that recommendation.

Android TV can accept custom Adhan audio: one fixed-length upload per request to
the general or Fajr slot. The phone is authorized before the body is read, and the
slot is replaced only after validation while Miqat is in the foreground. Uploads
are never retried automatically.

## Remote commands

`GET /v1/remote` returns the offered actions, discovered inputs and media state.
For a saved v1 TV, verify its pin, platform and grant and send only recognised, freshly advertised commands.
`POST /v1/command` accepts only `{id,value}` with an ID from `lan.json`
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
