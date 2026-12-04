// Plain-JVM Gradle build used by build-apk.sh to compile the Kotlin sources
// and run the unit tests without the Android Gradle Plugin.
pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { mavenCentral() } }
rootProject.name = "rokupad-container-build"
