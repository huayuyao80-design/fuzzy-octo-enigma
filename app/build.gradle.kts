plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.videolingo.live"
    compileSdk = 35
    defaultConfig { applicationId = "com.videolingo.live"; minSdk = 29; targetSdk = 35; versionCode = 2; versionName = "0.2"; ndk { abiFilters += "arm64-v8a" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    implementation("com.google.mlkit:translate:17.0.3")
}
