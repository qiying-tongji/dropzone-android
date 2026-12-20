# DropZone

DropZone 是一个本地优先的 Android 个人记忆库。把照片、链接、文字和日记关联到事件，再按日期、标签、文字或画面查找。

## 功能与限制

- **合集**：手动导入照片或授权索引相册，按人物、地点及标签浏览。
- **记忆拾取**：通过本机 Agent 对话检索、阅读资料与继续追问，回答可跳转原始来源。独立的“精准搜索”提供关键词、类型、日期和标签筛选，不启动模型。不会自动抓取网页全文。
- **可选本地 AI**：在“设置 → 隐私协议与 AI”开启智能整理，建立图文向量和可选图片描述。资料优先在本机处理，最近删除和隐藏资料不进入 AI 检索；模型缺失时仍可使用精准搜索。
- **逐次云端增强**：固定使用百炼北京，通过独立网关保护供应商密钥。每次由用户选择资料、预览实际问题和可选图片并确认；关闭或拒绝增强不影响本地功能。参见 [网关说明](server/README.md)。
- **流沙**：查看往年今日、年度回顾、提醒、日记和主题事件。
- **设置**：管理授权、识别与本地数据。照片依赖原始 URI，撤销权限或移动原图后可能无法读取。

应用使用网络权限下载配置的模型资源及处理用户逐次批准的云端请求，不会自动上传全相册。本地 AI 的业务实现在调试版和正式版共用；原 Chinese-CLIP 画面检索仍仅用于调试版。AI 的检索与规划可能遗漏或出错，行程等建议需要核实。

本地 AI 使用固定产物的 [EmbeddingGemma 2 图文模型](https://huggingface.co/litert-community/embeddinggemma-2-text-vision-440m-litert-lm) 和 [Gemma 4 E2B 视觉/生成模型](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm)。权重不随仓库或 APK 提供，资源分发仍需部署方准备；应用会验证固定版本的大小和 SHA-256。向量模型约 388MB，生成模型约 2.48GB，另需临时空间与运行内存。关闭图片理解不会自动删除既有描述，可使用隐私设置中的 AI 清理入口删除派生数据。

## 快速开始

需要 JDK 17、Android SDK Platform 37、Platform Tools，以及 Android 10（API 29）或更高版本的设备。项目使用 Gradle Wrapper 9.6.0，目标 API 为 35。

用 Android Studio 打开仓库根目录并同步，或配置 `ANDROID_HOME` 和 `PATH`，确保能运行 `adb`。也可以用 Android Studio 生成本机的 `local.properties`。首次构建需要下载依赖。

```sh
sh ./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.bitocean.dropzone/.MainActivity
```

Windows 下将 `sh ./gradlew` 换成 `.\gradlew.bat`，也可在连接设备后执行 `.\scripts\run.ps1`。多台设备时先设置 `ANDROID_SERIAL`。

## 仓库结构

```text
DropZone/
├── .github/workflows/            自动构建与测试
├── app/
│   ├── build.gradle.kts          应用配置与依赖
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/bitocean/dropzone/
│       │   │   ├── MainActivity.kt          生命周期和系统回调
│       │   │   ├── DropZoneApplication.kt   应用级依赖容器入口
│       │   │   ├── Navigation.kt、UiKit.kt  导航与基础控件
│       │   │   ├── *Screen.kt               页面与交互
│       │   │   ├── *ViewModel.kt            页面状态与后台任务
│       │   │   ├── *Repository.kt           数据访问与事务
│       │   │   ├── MemoryListView.kt        可复用资料列表
│       │   │   ├── Store.kt、MemoryExtras.kt 数据与关联
│       │   │   ├── Search.kt、PhotoLibrary.kt 检索与相册授权
│       │   │   ├── ai/                       本地模型、Agent 核心、索引与语义检索
│       │   │   └── *Worker.kt               识别、分组及提醒
│       │   ├── assets/           人脸模型、离线地名与声明
│       │   └── res/              图标、文案、颜色与尺寸
│       ├── debug/                调试版画面检索
│       ├── release/              正式版检索适配
│       ├── test/                 规则与状态测试
│       └── androidTest/          Android 平台回归
├── scripts/run.ps1               Windows 构建与启动
├── server/                       百炼北京增强网关，不含真实密钥
├── gradle/wrapper/               Gradle Wrapper 配置
├── gradlew、gradlew.bat          构建入口
├── gradle.properties             项目构建属性
├── build.gradle.kts              插件版本
└── settings.gradle.kts           模块与仓库声明
```

## 许可

仓库尚未声明项目源码许可证，公开可见不等于允许自由分发。第三方资源请分别查阅 [人脸模型许可](app/src/main/assets/face/LICENSE.txt) 和 [地名数据声明](app/src/main/assets/places/NOTICE.txt)。
