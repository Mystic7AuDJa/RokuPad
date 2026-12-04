Release signing
===============
The release key is not in the repository. Android only installs an update
over an existing install when both are signed with the same key, so keep the
original rokupad-release.p12 backed up somewhere private.

To sign release builds, put two files in this folder (both are gitignored):

  rokupad-release.p12    PKCS12 keystore, alias "rokupad"
  keystore.properties    passwords for the build scripts:

      storeFile=rokupad-release.p12
      storePassword=...
      keyAlias=rokupad
      keyPassword=...

Without them:
  gradlew assembleRelease          builds an unsigned APK (not installable)
  gradlew assembleDebug            builds a debug-signed APK you can sideload
  tools/container-build/build-apk.sh  signs with a throwaway key it makes in
                                   build-out/ and says so

A debug or throwaway-signed APK installs fine on a phone with no RokuPad on it,
but it will not install over the release build. Uninstall first (that clears
the saved TV and settings).

New key from scratch (only for a fork that never shipped):
  keytool -genkeypair -keystore rokupad-release.p12 -storetype PKCS12 \
    -alias rokupad -keyalg RSA -keysize 3072 -validity 18250
