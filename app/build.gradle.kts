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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":protocol"))
}

dependencies {
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.3.20")
    testImplementation("org.json:json:20240303")
}
