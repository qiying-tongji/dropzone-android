# DropZone

DropZone 是一个本地优先的 Android 个人记忆库。把照片、链接、文字和日记关联到事件，再按日期、标签、文字或画面查找。

## 功能与限制

- **合集**：手动导入照片或授权索引相册，按人物、地点及标签浏览。
- **搜索**：检索标题、正文、网址、OCR 文字与标签，并展示匹配依据。不会自动抓取网页全文。
- **流沙**：查看往年今日、年度回顾、提醒、日记、事件与记忆标尺。
- **设置**：管理授权、识别与本地数据。照片依赖原始 URI，撤销权限或移动原图后可能无法读取。

应用不申请网络权限，文字识别与检索均在设备上完成。正式版支持文字、标签和日期检索；按画面内容搜索仅在另装 Chinese-CLIP 模型的调试版中可用。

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
│       │   │   └── *Worker.kt               识别、分组及提醒
│       │   ├── assets/           人脸模型、离线地名与声明
│       │   └── res/              图标、文案、颜色与尺寸
│       ├── debug/                调试版画面检索
│       ├── release/              正式版检索适配
│       ├── test/                 规则与状态测试
│       └── androidTest/          Android 平台回归
├── scripts/run.ps1               Windows 构建与启动
├── gradle/wrapper/               Gradle Wrapper 配置
├── gradlew、gradlew.bat          构建入口
├── gradle.properties             项目构建属性
├── build.gradle.kts              插件版本
└── settings.gradle.kts           模块与仓库声明
```

## 许可

仓库尚未声明项目源码许可证，公开可见不等于允许自由分发。第三方资源请分别查阅 [人脸模型许可](app/src/main/assets/face/LICENSE.txt) 和 [地名数据声明](app/src/main/assets/places/NOTICE.txt)。
