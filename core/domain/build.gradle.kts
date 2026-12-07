import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure Kotlin JVM module. It must not apply an Android plugin or depend on AndroidX.
plugins {
    alias(libs.plugins.kotlin.jvm)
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

    testImplementation(libs.junit)
}
