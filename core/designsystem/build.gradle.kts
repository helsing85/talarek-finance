plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.helsing85.finance.core.designsystem"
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
    api(project(":core:model"))
    implementation(project(":core:domain"))
    api(platform(libs.compose.bom))
    api(libs.compose.material3)
    api(libs.compose.material.icons)
    api(libs.compose.material.icons.extended)
    api(libs.compose.ui)
    api(libs.compose.ui.tooling.preview)
    debugApi(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
}
