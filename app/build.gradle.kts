import java.util.Properties

plugins {
    id("com.android.application")
}

android {
    namespace = "app.glassdrive"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.glassdrive"
        minSdk = 31
        targetSdk = 36
        versionCode = 310
        versionName = "2.10.10"
    }

    // Own key (.signing/, git-ignored): debug and release share it so updates install over each other.
    val signingProps = rootProject.file(".signing/signing.properties")
    if (signingProps.exists()) {
        val p = Properties().apply { signingProps.inputStream().use { load(it) } }
        signingConfigs.create("glassdrive") {
            storeFile = rootProject.file(".signing/glassdrive.keystore")
            storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias")
            keyPassword = p.getProperty("storePassword")
        }
        buildTypes.getByName("debug").signingConfig = signingConfigs.getByName("glassdrive")
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("glassdrive")
    }

    buildFeatures { buildConfig = true }

    sourceSets {
        // design/ holds the shared token export and the font: one copy for the app and for NeoKit
        getByName("main").assets.directories.add("../design/assets")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))
    // AAP protocol layer for the dongle mode: same pure Kotlin/JVM module as v1
    implementation(project(":protocol"))
    // MediaControllerCompat: shuffle/repeat of other apps' sessions (the platform API has no getters for them)
    implementation("androidx.media:media:1.7.0")
    // Shizuku + hidden-API bypass for hosting foreign apps (Maps) on a trusted VirtualDisplay.
    // Paul approved Shizuku on 16.12 ("shizuku nutzen ist voll ok"); both are in the offline cache,
    // so --offline builds stay green. Only used by app/glassdrive/maps (off by default).
    implementation("dev.rikka.shizuku:api:13.1.5")
    // the provider hands Shizuku's binder to the app; without it Shizuku always looks "off"
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
    // Shizuku's api pins androidx.annotation:1.3.0, which is not in the offline cache; pin a cached
    // higher version so the transitive resolves offline (annotations are backward compatible).
    implementation("androidx.annotation:annotation:1.9.1")
    // unit tests for the pure PCM maths ported with the dongle audio path (test-only, not in the APK)
    testImplementation("junit:junit:4.13.2")
}

