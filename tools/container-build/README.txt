Container build (how the APK in the zip was made, without the Android SDK)
  build-apk.sh        aapt2 resources -> Kotlin 2.0.21 compile + JUnit tests ->
                      dx dex (min API 26) -> guard against invokedynamic ->
                      zipalign -> apksigner sign + verify
  build.gradle.kts    plain Kotlin/JVM Gradle build of app/src (no AGP)
Why Kotlin 2.0.21 here: dx (the old dexer Ubuntu ships) cannot handle
invokedynamic; Kotlin 2.0.21's standard library has very few such sites and
the build fails if app code reaches any of them. Android Studio uses D8 and
Kotlin 2.3.21 instead (the source compiles and tests pass with both).
Run: GRADLE=/path/to/gradle tools/container-build/build-apk.sh [out.apk]
