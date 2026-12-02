import java.util.Properties

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

// Release signing (Play upload key) and version, from Gradle properties, environment variables or
// local.properties (gitignored). The keystore never goes in the repo: the release workflow decodes
// it from Actions secrets (docs/PLAY_RELEASE.md). Without it, release builds are unsigned.
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun setting(name: String): String? =
    (findProperty(name) as String?) ?: System.getenv(name) ?: localProperties.getProperty(name)

android {
    namespace = "com.papertrading.android"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        // The Play Store identity: permanent once uploaded.
        applicationId = "com.serratocreations.paperleague"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        // Every upload to Play needs a higher versionCode; the release workflow sets it per run.
        versionCode = setting("VERSION_CODE")?.toInt() ?: 1
        versionName = setting("VERSION_NAME") ?: "0.1.0-beta"
    }
    signingConfigs {
        val store = setting("UPLOAD_STORE_FILE")
        if (store != null) {
            create("upload") {
                storeFile = rootProject.file(store)
                storePassword = setting("UPLOAD_STORE_PASSWORD")
                keyAlias = setting("UPLOAD_KEY_ALIAS") ?: "upload"
                keyPassword = setting("UPLOAD_KEY_PASSWORD") ?: setting("UPLOAD_STORE_PASSWORD")
                storeType = "pkcs12"
            }
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("upload")?.let { signingConfig = it }
        }
    }
    lint {
        // The app has no fragments (one ComponentActivity). This check fires only because Google Play
        // services, under Firebase Analytics, pulls an old androidx.fragment onto the classpath; it
        // matters only for apps that request results from a FragmentActivity.
        disable += "InvalidFragmentVersionForActivityResult"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(projects.composeApp)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime)
    // Google Analytics for Firebase (usage analytics, opt-out in Profile). Configured from AppConfig, no google-services.json.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
}
