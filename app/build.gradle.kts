// 设置应用的 Android 版本范围、编译目标和端侧识别依赖。
plugins { id("com.android.application") }
android {
    namespace = "com.bitocean.dropzone"
    compileSdk = 37
    defaultConfig { applicationId = "com.bitocean.dropzone"; minSdk = 29; targetSdk = 35; versionCode = 1; versionName = "0.1.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
 implementation("com.microsoft.onnxruntime:onnxruntime-android:1.23.2")
 implementation("com.google.mlkit:face-detection:16.1.7")
 implementation("androidx.activity:activity:1.7.2")
 implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
 implementation("com.google.mlkit:image-labeling:17.0.9")
 implementation("androidx.work:work-runtime-ktx:2.10.1")
}
