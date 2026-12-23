plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.nidaai.app"
    compileSdk = 35

    defaultConfig {
        val apiBaseUrl = providers.gradleProperty("WADEH_API_BASE_URL").orElse("https://wadeh-api.onrender.com").get()
        val firebaseApiKey = providers.gradleProperty("WADEH_FIREBASE_API_KEY").orElse("").get()
        val firebaseAppId = providers.gradleProperty("WADEH_FIREBASE_APP_ID").orElse("").get()
        val firebaseSenderId = providers.gradleProperty("WADEH_FIREBASE_SENDER_ID").orElse("").get()
        val firebaseProjectId = providers.gradleProperty("WADEH_FIREBASE_PROJECT_ID").orElse("").get()
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\\"$firebaseApiKey\\"")
        buildConfigField("String", "FIREBASE_APP_ID", "\\"$firebaseAppId\\"")
        buildConfigField("String", "FIREBASE_SENDER_ID", "\\"$firebaseSenderId\\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\\"$firebaseProjectId\\"")
        applicationId = "com.nidaai.app"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("io.agora.rtc:voice-sdk:4.7.1")
    implementation("com.google.firebase:firebase-messaging:24.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
