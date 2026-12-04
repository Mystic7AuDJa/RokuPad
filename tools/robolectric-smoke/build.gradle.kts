import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { kotlin("jvm") version "2.0.21" }

val work = providers.gradleProperty("work").get() // build-out/work from build-apk.sh
val appJar = providers.gradleProperty("appJar").get()
val androidJar = providers.gradleProperty("androidJar").get()

// Tell Robolectric where the compiled resources and manifest are (the same
// file the Android Gradle Plugin normally writes).
val testConfig = layout.buildDirectory.dir("generated/robolectric-config")
val writeConfig by tasks.registering {
    outputs.dir(testConfig)
    doLast {
        val f = testConfig.get().file("com/android/tools/test_config.properties").asFile
        f.parentFile.mkdirs()
        f.writeText("android_merged_manifest=$work/AndroidManifest.xml\nandroid_resource_apk=$work/base.apk\nandroid_custom_package=app.rokupad\n")
    }
}
sourceSets { test { resources.srcDir(testConfig) } }
tasks.named("processTestResources") { dependsOn(writeConfig) }

dependencies {
    testImplementation(files(appJar))
    testCompileOnly(files(androidJar))
    testRuntimeOnly(files(androidJar)) // as AGP does: Robolectric reads @Config defaults outside its sandbox
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1") {
        // These two live only on Google's Maven server.
        exclude(group = "androidx.test")
        exclude(group = "androidx.test.espresso")
    }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

tasks.test {
    workingDir = file("../..")
    systemProperty("robolectric.logging", "stdout")
    maxHeapSize = "3g"
    testLogging { events("passed", "skipped", "failed"); showStandardStreams = false; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
