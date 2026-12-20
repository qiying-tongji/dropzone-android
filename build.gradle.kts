// 统一声明 Android 构建插件版本，由应用模块启用。
// LiteRT-LM 0.21 的元数据为 Kotlin 2.4，使用已在独立探针验证的工具链。
buildscript {
    repositories { google(); mavenCentral() }
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.0") }
}
plugins {
    id("com.android.application") version "9.1.1" apply false
}
