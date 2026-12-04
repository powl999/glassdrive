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
        versionCode = 1
        versionName = "0.0.1-m0"
    }

    // Own key (.signing/, git-ignored): Melo's car app only accepts hosts it knows by certificate.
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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":protocol"))
    implementation("androidx.car.app:app:1.7.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
}

dependencies {
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.3.20")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
