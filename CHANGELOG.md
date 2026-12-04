# Changelog

## Unreleased
- Builds work without the release key: Gradle falls back to unsigned/debug,
  build-apk.sh signs with a throwaway key and warns.
- build-apk.sh: fixed the download message ending up in the jar path on a
  fresh cache; retry Maven Central rate limits.

## 0.1.0 (version code 1), 2026-12-01
First build.
- Remote: power (reads the TV's power state; long-press for the other power
  key), Home, Back, D-pad + OK, replay, options, rewind/play/fast-forward,
  volume, mute, channel, input picker. Hold arrows/volume/channel to repeat.
- Finds the TV by SSDP, by typing its IP, or by scanning the home subnet.
  Remembers the TV by serial and re-finds it if its IP changes.
- Phone keyboard: live typing mirrored to the TV, or send a whole line;
  clear field; Enter; correct encoding of spaces, symbols and emoji.
- App launcher grid with icons and the running app marked; hides itself
  cleanly if the TV doesn't offer the app list.
- Explains "control blocked" with the TV settings steps; silent control check.
- Settings, Diagnostics (copyable request log, typed letters hidden), Help.
- Phone volume buttons control TV volume; Quick Settings power tile.
- Fixed before release (found by the screen smoke test): arrow/volume/channel
  keys ignored non-touch clicks (keyboard, Switch Access, Voice Access).
- tools/probe/probe.sh: fixed the get helper's argument handling.
