// Optional screen smoke test: runs the real Activities on Robolectric
// (Android framework on the JVM) against the mock ECP server.
// Run after build-apk.sh: tools/robolectric-smoke/run-smoke.sh
pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { mavenCentral() } }
rootProject.name = "rokupad-robolectric-smoke"
