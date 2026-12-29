plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}

// Forward an optional Robolectric Maven mirror from the Gradle CLI to forked test JVMs (used in CI).
val robolectricRepoUrl = providers.systemProperty("robolectric.dependency.repo.url").orNull
if (robolectricRepoUrl != null) {
    subprojects {
        tasks.withType<Test>().configureEach {
            systemProperty("robolectric.dependency.repo.url", robolectricRepoUrl)
        }
    }
}
