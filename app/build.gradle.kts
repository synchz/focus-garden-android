import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "org.synchz.focusgarden"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.synchz.focusgarden"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        // Unsigned on purpose: no signing config or key lives in the repository. CI builds this
        // variant on every PR so an R8 or resource shrinking regression fails the build.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    lint {
        // "A newer version is available" notices. Their result depends on what the Maven
        // repositories publish on the day lint runs, not on this code, and every version in
        // gradle/libs.versions.toml was chosen and verified on purpose (see
        // docs/architecture/001-architecture-decision.md). Upgrades are planned as their own staged
        // migration, one major step per change, not taken from a lint notice. Every other check
        // stays at its default severity. The notices are reported against the version catalog and
        // the Gradle wrapper, which only the :app lint report covers, so this block lives here.
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // :app is the only module that sees both the contracts and their implementations.
    implementation(project(":feature:focus"))
    implementation(project(":feature:garden"))
    implementation(project(":feature:history"))
    implementation(project(":core:domain"))
    implementation(project(":core:data"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)

    implementation(libs.androidx.activity.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(testFixtures(project(":core:domain")))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    // Fake clocks for instrumented tests that seed an in-memory Room repository.
    androidTestImplementation(testFixtures(project(":core:domain")))
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
