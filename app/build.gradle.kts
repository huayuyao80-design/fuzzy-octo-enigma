plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.videolingo.live"
    compileSdk = 35
    androidResources { noCompress += listOf("bin", "zip", "onnx") }
    defaultConfig { applicationId = "com.videolingo.live.next"; minSdk = 29; targetSdk = 35; versionCode = 7; versionName = "0.5"; ndk { abiFilters += if (project.hasProperty("emulator")) "x86_64" else "arm64-v8a" } }
    defaultConfig { testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    ndkVersion = "27.2.12479018"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-japanese:16.0.1")
    implementation("com.google.mlkit:text-recognition-korean:16.0.1")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
    implementation("androidx.core:core:1.15.0")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    testImplementation("junit:junit:4.13.2")
}
