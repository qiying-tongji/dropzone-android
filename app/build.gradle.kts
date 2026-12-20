// 设置应用的 Android 版本范围、编译目标和端侧识别依赖。
plugins { id("com.android.application") }
android {
    namespace = "com.bitocean.dropzone"
    compileSdk = 37
    defaultConfig { applicationId = "com.bitocean.dropzone"; minSdk = 29; targetSdk = 35; versionCode = 1; versionName = "0.1.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    defaultConfig { testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    buildTypes {
        getByName("debug") {
            if (providers.gradleProperty("searchLatency").isPresent) applicationIdSuffix = ".latency"
            if (providers.gradleProperty("mixedPoc").isPresent) applicationIdSuffix = ".mixedpoc"
        }
    }
}
// 两种构建变体都执行同一套规则与状态测试，覆盖正式版适配。
androidComponents {
    beforeVariants(selector().all()) { variant ->
        variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
    }
}
dependencies {
 implementation("androidx.recyclerview:recyclerview:1.3.2")
 implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.6.1")
 implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.6.1")
 implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.6.1")
 implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
 testImplementation("junit:junit:4.13.2")
 testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
 androidTestImplementation("androidx.test.ext:junit:1.1.5")
 androidTestImplementation("androidx.test:runner:1.5.2")
 androidTestImplementation("androidx.test:core:1.5.0")
 androidTestImplementation("androidx.work:work-testing:2.10.1")
 implementation("com.microsoft.onnxruntime:onnxruntime-android:1.23.2")
 implementation("com.google.mlkit:face-detection:16.1.7")
 implementation("androidx.activity:activity:1.7.2")
 implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
 implementation("com.google.mlkit:image-labeling:17.0.9")
 implementation("androidx.work:work-runtime-ktx:2.10.1")
}
