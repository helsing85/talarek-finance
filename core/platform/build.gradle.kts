plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.helsing85.finance.core.platform"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:backup"))
    api(project(":core:data"))
    api(project(":core:importer"))
    api(project(":core:rates"))
    api(project(":core:sftp"))
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.serialization.json)
    api(libs.androidx.biometric)
    api(libs.androidx.fragment)
    implementation(libs.androidx.work.runtime)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.robolectric)
}
