// Standard Android Studio build: the spec's known-good fallback stack
// (AGP 8.13.2 + Gradle 8.14.3 + Kotlin 2.3.21). Not used to build the APK in
// the zip, which was built with tools/container-build (Kotlin 2.0.21).
plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.3.21" apply false
}
