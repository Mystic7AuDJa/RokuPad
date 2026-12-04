import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { kotlin("jvm") version "2.0.21" }

// Paths come from build-apk.sh.
val androidJar = providers.gradleProperty("androidJar").get()
val genDir = providers.gradleProperty("genDir").get()

sourceSets {
    main {
        kotlin.srcDirs("../../app/src/main/java")
        java.srcDirs(genDir) // R.java from aapt2
    }
    test { kotlin.srcDirs("../../app/src/test/java") }
}

dependencies {
    compileOnly(files(androidJar))
    testImplementation("junit:junit:4.13.2")
}

java { sourceCompatibility = JavaVersion.VERSION_1_8; targetCompatibility = JavaVersion.VERSION_1_8 }

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_1_8)
        // dx only understands Java 7-style bytecode: no invokedynamic lambdas.
        freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xno-param-assertions", "-Xno-call-assertions")
    }
}

tasks.test {
    // Run tests against the source tree so they find tools/mock-ecp.
    workingDir = file("../..")
    testLogging { events("passed", "skipped", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

tasks.register<Copy>("runtimeJars") {
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("runtime-jars"))
}
