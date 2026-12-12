plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "app.helsing85.finance"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.helsing85.finance"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "0.2.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        // English and Polish only (the app has no other strings), so libraries' other languages are left out too.
        localeFilters += listOf("en", "pl")
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        // Optimized like a release (R8 shrinking and optimizing, not debuggable), but with the debug id and key, so it
        // installs over the debug app and keeps its data. For judging speed and smoothness on a phone (2026-11-20).
        create("optimized") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-optimized"
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:platform"))
    implementation(project(":feature:about"))
    implementation(project(":feature:accounts"))
    implementation(project(":feature:datatools"))
    implementation(project(":feature:reports"))
    implementation(project(":feature:schedules"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:transactions"))
    implementation(project(":feature:widgets"))

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.hilt.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.hilt.android)
    implementation(libs.serialization.json)
    ksp(libs.hilt.compiler)

    androidTestImplementation(project(":core:importer"))
    androidTestImplementation(testFixtures(project(":core:importer")))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.truth)
}
