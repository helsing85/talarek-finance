import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// The release key stays outside the repository: keystore.properties (gitignored) names its file, alias and passwords.
// Without it, a release build stops instead of making an APK signed with some other key.
val releaseKeyFile = rootProject.file("keystore.properties")
val releaseKey = Properties().apply { if (releaseKeyFile.isFile) releaseKeyFile.inputStream().use(::load) }

android {
    namespace = "app.helsing85.finance"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.helsing85.finance"
        minSdk = 26
        targetSdk = 36
        versionCode = 8
        versionName = "0.2.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        // English and Polish only (the app has no other strings), so libraries' other languages are left out too.
        localeFilters += listOf("en", "pl")
    }

    signingConfigs {
        if (releaseKeyFile.isFile) {
            create("release") {
                storeFile = file(releaseKey.getProperty("storeFile"))
                storePassword = releaseKey.getProperty("storePassword")
                keyAlias = releaseKey.getProperty("keyAlias")
                keyPassword = releaseKey.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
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
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val checkReleaseKey by tasks.registering {
    inputs.property("hasReleaseKey", releaseKeyFile.isFile)
    doLast {
        check(inputs.properties["hasReleaseKey"] == true) {
            "A release build needs keystore.properties with storeFile, storePassword, keyAlias and keyPassword."
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(checkReleaseKey) }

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
