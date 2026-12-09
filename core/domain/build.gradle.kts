import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure Kotlin JVM module. It must not apply an Android plugin or depend on AndroidX.
plugins {
    alias(libs.plugins.kotlin.jvm)
    // Test fixtures hold the repository contract test suite and the fake clocks, so the in-memory
    // repository (JVM tests) and the Room repository (instrumented tests) run the same checks.
    `java-test-fixtures`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Flow appears in the repository contract, so it is part of this module's API.
    api(libs.kotlinx.coroutines.core)

    testFixturesApi(libs.junit)
    testFixturesApi(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
}
