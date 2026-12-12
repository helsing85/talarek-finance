import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-test-fixtures`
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
    api(project(":core:backup"))
    api(project(":core:database"))
    api(project(":core:domain"))
    implementation(libs.coroutines.core)

    testFixturesImplementation(libs.sqlite.bundled)

    testImplementation(libs.bouncycastle)
    testImplementation(libs.junit)
    testImplementation(libs.truth)
}
