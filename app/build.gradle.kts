plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val rustoreKeystorePath = System.getenv("RUSTORE_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val rustoreStorePassword = System.getenv("RUSTORE_STORE_PASSWORD")
val rustoreKeyAlias = System.getenv("RUSTORE_KEY_ALIAS")
val rustoreKeyPassword = System.getenv("RUSTORE_KEY_PASSWORD")

android {
    namespace = "ru.doctorakb"
    compileSdk = 35
    defaultConfig {
        applicationId = "ru.doctorakb"
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "1.2.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }

    signingConfigs {
        if (rustoreKeystorePath != null) {
            create("ruStore") {
                storeFile = file(rustoreKeystorePath)
                storePassword = rustoreStorePassword
                keyAlias = rustoreKeyAlias
                keyPassword = rustoreKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            if (rustoreKeystorePath != null) {
                signingConfig = signingConfigs.getByName("ruStore")
            }
        }
    }

    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
