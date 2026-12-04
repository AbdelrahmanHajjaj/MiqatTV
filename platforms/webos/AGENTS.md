# LG webOS rules

Follow the root [AGENTS.md](../../AGENTS.md). Setup and builds: [LG webOS](../../docs/WEBOS.md).

- Ship code that runs on WebKit 538.2 (app) and Node 0.10.25 (service). The ES5
  parse check does not catch missing APIs; avoid anything those runtimes lack.
- Never edit `build/`. Edit canonical sources and rebuild.
- Preserve the input and audio lifecycle, temporary volume ownership,
  duplicate/expired alert handling and once-per-boot startup.
- The service starts on demand. Do not add a global remote listener, standby
  wake, system Home replacement or root recipes.
- Browser mocks and live diagnostics do not prove picture or sound. Get a ready
  watcher before audible, power or physical-remote checks.
- LG capture APIs miss the video plane. Never present a desktop capture as a TV
  screenshot.
- Keep device state, credentials and media under ignored `state/`. Physical-TV
  deployment needs explicit instruction.
