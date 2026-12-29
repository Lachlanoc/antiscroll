import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure JVM module: no Android dependencies allowed.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        // Compile against the Java 17 API, not whatever the running JDK offers.
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

dependencies {
    api(project(":core:model"))
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
}

val fixturesDir = rootProject.layout.projectDirectory.dir("fixtures")

tasks.test {
    inputs.dir(fixturesDir).withPropertyName("fixtures").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("antiscroll.fixturesDir", fixturesDir.asFile.absolutePath)
}
