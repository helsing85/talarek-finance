import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    api(project(":core:database"))
    api(project(":core:domain"))
    api(project(":core:rates"))
    api(libs.coroutines.core)

    testImplementation(project(":core:backup"))
    testImplementation(project(":core:importer"))
    testImplementation(libs.junit)
    testImplementation(libs.truth)
}
