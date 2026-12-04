# Repository

[MiqatTV](https://github.com/AbdelrahmanHajjaj/MiqatTV) contains the standalone
Android phone app with its TV companion/setup mode, Android TV, LG webOS, the
shared rules/data/design sources and the bilingual website. The name does not
limit the product to TVs. An iPhone port is in development under
[companion/ios](../companion/ios/README.md); Samsung/Tizen and Roku are not
implemented. [Architecture](ARCHITECTURE.md) owns module boundaries.

Validate checks affected consumers on PRs. Build creates Development artifacts
or a Staging candidate on demand. Promote to Production runs Device simulation,
promotes the verified packages and deploys the website. See [CI](CI.md) and
[Releasing](RELEASING.md).

MIT and third-party notices stay with distributed builds. Credentials, private
device state, raw logs and build outputs stay out of Git, under ignored `state/`.
Public screenshots are the sanitized captures in `docs/screenshots/`, with
[provenance](screenshots/README.md).
