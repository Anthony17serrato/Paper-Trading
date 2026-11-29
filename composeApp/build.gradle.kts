import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

// Firebase config for the online league and analytics, from (in priority order) Gradle
// properties, environment variables, local.properties (gitignored) or firebase.properties (committed:
// these values identify the project and aren't secret; the database rules protect the data).
// Missing values build an offline-only app.
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val firebaseProperties = Properties().apply {
    rootProject.file("firebase.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun appConfig(name: String): String =
    (findProperty(name) as String?) ?: System.getenv(name) ?: localProperties.getProperty(name)
        ?: firebaseProperties.getProperty(name) ?: ""

val generateAppConfig by tasks.registering {
    val apiKey = appConfig("FIREBASE_API_KEY")
    val databaseUrl = appConfig("FIREBASE_DATABASE_URL")
    val emulatorHost = appConfig("FIREBASE_EMULATOR_HOST")
    val projectId = appConfig("FIREBASE_PROJECT_ID")
    val androidAppId = appConfig("FIREBASE_ANDROID_APP_ID")
    // The price + AI league feed (docs/FEED.md), published by .github/workflows/feed.yml.
    val feedBaseUrl = appConfig("FEED_BASE_URL").ifBlank { "https://anthony17serrato.github.io/Paper-Trading" }
    val outputDir = layout.buildDirectory.dir("generated/appconfig/kotlin")
    inputs.property("apiKey", apiKey)
    inputs.property("databaseUrl", databaseUrl)
    inputs.property("emulatorHost", emulatorHost)
    inputs.property("projectId", projectId)
    inputs.property("androidAppId", androidAppId)
    inputs.property("feedBaseUrl", feedBaseUrl)
    outputs.dir(outputDir)
    doLast {
        val file = outputDir.get().file("com/papertrading/AppConfig.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package com.papertrading
            |
            |/** Generated from build properties (FIREBASE_*, FEED_BASE_URL). Do not edit. */
            |object AppConfig {
            |    const val FIREBASE_API_KEY = "$apiKey"
            |    const val FIREBASE_DATABASE_URL = "$databaseUrl"
            |    /** Local Firebase emulator host for development builds; empty in release builds. */
            |    const val FIREBASE_EMULATOR_HOST = "$emulatorHost"
            |    /** Firebase project and Android app (Google Analytics for Firebase); empty = no analytics. */
            |    const val FIREBASE_PROJECT_ID = "$projectId"
            |    const val FIREBASE_ANDROID_APP_ID = "$androidAppId"
            |    /** Where prices, charts and the AI league are published. */
            |    const val FEED_BASE_URL = "$feedBaseUrl"
            |}
            |""".trimMargin(),
        )
    }
}

kotlin {
    // Shared code + UI for Android. The installable app lives in :androidApp (AGP 9 structure).
    android {
        namespace = "com.papertrading.shared"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    // Desktop target: handy for fast UI iteration (`./gradlew :composeApp:run`) and JVM unit tests.
    jvm("desktop")

    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "kotlin.time.ExperimentalTime",
            "kotlinx.coroutines.FlowPreview",
            "kotlinx.coroutines.ExperimentalCoroutinesApi",
        )
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateAppConfig)
        }
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
            implementation(libs.compose.material3.navigation.suite)
            implementation(libs.compose.material.icons.extended)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.io.core)
            implementation(libs.ktor.client.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.kotlinx.coroutines.android)
            implementation(libs.ktor.client.okhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        getByName("desktopMain").dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
            implementation(libs.ktor.client.okhttp)
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.papertrading.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "PaperTrading"
            packageVersion = "1.0.0"
        }
    }
}
