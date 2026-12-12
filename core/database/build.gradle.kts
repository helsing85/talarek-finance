import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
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

room3 {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    api(project(":core:model"))
    api(libs.room3.runtime)
    api(libs.sqlite.bundled)
    implementation(libs.coroutines.core)
    ksp(libs.room3.compiler)

    testImplementation(project(":core:domain"))
    testImplementation(libs.junit)
    testImplementation(libs.truth)
}
