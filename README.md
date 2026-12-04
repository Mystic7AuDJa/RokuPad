# RokuPad

Android Wi-Fi remote and phone keyboard for Roku TVs. It talks to the TV
directly over your home network (Roku's ECP, port 8060). No cloud, no
accounts, no analytics.

Sideloaded, not on the Play Store. Android 8.0+ (minSdk 26, targetSdk 36).
0.1.0 has been used on a Sharp Roku TV with an Android 15 phone.

## Features

- Remote: power (reads the TV's power state; long-press sends the other power
  key), Home, Back, D-pad + OK, replay, options, rewind / play / fast-forward,
  volume, mute, channel, input picker. Hold arrows, volume or channel to repeat.
- Finds the TV by SSDP, by typed IP, or by scanning the local /24. Remembers
  the TV by serial number and finds it again if its IP changes.
- Phone keyboard: live typing mirrored to the TV, or send a whole line.
  Backspace, Enter, clear field. Spaces, symbols and emoji are encoded per
  code point.
- App grid with icons; the running app is marked. Hidden if the TV doesn't
  answer `/query/apps`.
- Tells you when the TV is blocking remote apps and how to fix it.
- Phone volume buttons control TV volume while the app is open.
- Quick Settings power tile.
- Diagnostics screen with a copyable request log (typed letters are masked).

## Install

Grab `RokuPad-v0.1.0.apk` from the [Releases](../../releases) page.

1. Copy the APK to the phone (USB file transfer, Drive, email, whatever).
2. Open it from Files. Android will ask to allow installs from that source:
   Settings > Allow from this source > Back.
3. Install. Play Protect may warn about an unknown developer; "More details >
   Install anyway" is expected for any sideloaded app.

Or with ADB: `adb install -r RokuPad-v0.1.0.apk`

Updates install over the old version and keep your settings, as long as both
are signed with the same key (see [Signing](#signing)).

No runtime permissions. It uses internet (to reach the TV), network/Wi-Fi
state, and a multicast lock while searching.

## TV setup

1. TV and phone on the same Wi-Fi (not a guest network).
2. Allow control from phone apps:
   Settings > System > Advanced system settings > External control (may be
   called "Control by mobile apps") > Network access. Use "Default" or
   "Enabled". Try "Permissive" only if keys are still blocked. "Disabled" can
   only be undone with the physical remote.
3. Optional: give the TV a DHCP reservation on your router so its IP never
   changes. The TV's IP is under Settings > Network > About.

TV software updates have been reported to reset step 2 to Limited.

## Troubleshooting

Can't find the TV:
- Guest network, or phone and TV on different subnets/VLANs.
- AP / client isolation on the router or extender.
- Mesh systems and IGMP snooping can drop SSDP. Type the IP instead.
- A VPN on the phone can grab local traffic. RokuPad binds to Wi-Fi by default
  (Settings > Send over Wi-Fi), but some VPNs block LAN access entirely.
- "Scan subnet" in Find TV checks all 254 addresses for port 8060.

Keys don't work but the TV is found: Network access is Limited/Disabled or was
reset by an update. The app shows the steps.

## Building

### Android Studio / Gradle

Open the repo root. AGP 8.13.2, Gradle 8.14.3 (wrapper included), Kotlin
2.3.21, JDK 17+.

```
./gradlew assembleDebug     # debug-signed, installable
./gradlew assembleRelease   # signed only if signing/keystore.properties exists
./gradlew test              # unit tests; end-to-end tests need python3 on PATH
```

Known issue: this Gradle setup hasn't been built yet. 0.1.0 was built with the
script below. The source compiles and the tests pass on Kotlin 2.3.21 (JVM).

### Without the Android SDK

`tools/container-build/build-apk.sh` builds the APK with Ubuntu's packaged
Android tools (aapt2, dx, zipalign, apksigner), Robolectric's `android-all`
framework jars from Maven Central, Kotlin 2.0.21 and Gradle. This is how the
0.1.0 release was built. Package list is at the top of the script.

```
GRADLE=/path/to/gradle tools/container-build/build-apk.sh out/RokuPad.apk
```

Kotlin is pinned to 2.0.21 there because `dx` can't handle invokedynamic. The
script fails if app code reaches any.

Other tools:
- `tools/robolectric-smoke/run-smoke.sh`: screen smoke tests against the mock TV.
- `tools/api-check/api_check.py`: checks framework calls against API 26.
- `tools/mock-ecp/mock_ecp.py`: fake Roku (Python 3, stdlib only). Flags:
  `--limited`, `--limited-401`, `--slow-ms N`, `--drop-every N`, `--standby`,
  `--no-apps`, `--serial X`.
- `tools/probe/probe.sh` / `probe.ps1`: records how a real TV answers. The
  last section powers the TV off and on and only runs if you type YES; keep
  the physical remote nearby. Output goes to `tools/probe/fixtures/`, which is
  gitignored because it holds the TV's serial and MAC.

### Signing

The release key is not in the repo. See `signing/README-SIGNING.txt`. Without
it, Gradle gives unsigned/debug builds and `build-apk.sh` signs with a
throwaway key. Neither installs over a release-signed RokuPad.

## Known issues

Not yet confirmed on real hardware:
- What a blocked request returns on every Roku OS version (RokuPad treats
  401, 403, or a body saying "not allowed" / "Limited mode" as blocked).
- `PowerOn` and `Power` from standby (used by the rokuecp library, not in
  Roku's docs) and the effect of Fast TV Start.
- Space sent as `%20` vs `+`. Not every Roku app accepts phone typing; use the
  TV's on-screen keyboard when one doesn't.
- Input list is fixed (HDMI 1-4, AV, Antenna); hide the ones you don't have in
  Settings > Inputs.

## Credits

Built from Roku's ECP docs. RoMote, Jaku, rokuecp and python-roku were read
for API shape and key names; see `NOTICES.txt`. Not affiliated with Roku, Inc.

## Changelog

See `CHANGELOG.md`.
