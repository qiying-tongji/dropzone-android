// 设置应用的 Android 版本范围、编译目标和端侧识别依赖。
plugins { id("com.android.application") }
android {
    namespace = "com.bitocean.dropzone"
    compileSdk = 37
    defaultConfig { applicationId = "com.bitocean.dropzone"; minSdk = 29; targetSdk = 35; versionCode = 1; versionName = "0.1.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    defaultConfig { testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    // 本机联调可只打包目标 ABI 以节省模拟器空间；不传参数时保持完整架构集合。
    providers.gradleProperty("dropzoneTargetAbi").orNull?.let { abi ->
        require(abi in setOf("x86_64", "arm64-v8a", "armeabi-v7a", "x86"))
        defaultConfig { ndk { abiFilters += abi } }
    }
    buildFeatures { buildConfig = true }
    // 地址由发行构建注入；用户界面不暴露服务地址或供应商密钥。
    buildTypes {
        debug {
            buildConfigField("String", "AI_GATEWAY_URL", "\"http://127.0.0.1:8765/v1/enhance\"")
            // 保留主分支的独立测试包名，避免评测时覆盖普通调试版数据。
            if (providers.gradleProperty("searchLatency").isPresent) applicationIdSuffix = ".latency"
            if (providers.gradleProperty("mixedPoc").isPresent) applicationIdSuffix = ".mixedpoc"
        }
        release {
            val gateway = providers.gradleProperty("dropzoneAiGatewayUrl").orNull.orEmpty()
            require(gateway.isEmpty() || (gateway.startsWith("https://") && !gateway.contains('"') && !gateway.contains('\\')))
            buildConfigField("String", "AI_GATEWAY_URL", "\"$gateway\"")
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
 implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
 implementation("androidx.recyclerview:recyclerview:1.3.2")
 implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.10.0")
 implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.10.0")
 implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
 implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
 testImplementation("junit:junit:4.13.2")
 testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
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
