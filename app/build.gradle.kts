plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.metavitae.artar"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.metavitae.artar"
        minSdk = 29
        targetSdk = 34
        versionCode = 10
        versionName = "0.5.2"
    }
    // Test-only key (not a release key) kept in the repo so every CI build installs over the last one.
    signingConfigs {
        getByName("debug") {
            storeFile = file("artar-debug.jks")
            storePassword = "android"
            keyAlias = "artar"
            keyPassword = "android"
        }
    }
    buildTypes { getByName("debug") { signingConfig = signingConfigs.getByName("debug") } }
    buildFeatures { buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

tasks.withType<Test> { testLogging { events("passed", "failed"); showStandardStreams = true } }

dependencies {
    implementation(project(":kithe-link"))
    // QR codes: the host shows its table, the friend scans it (same library as Classic Casino)
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.ar:core:1.44.0")
    implementation("androidx.activity:activity-ktx:1.9.0")
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    testImplementation("junit:junit:4.13.2")
}
