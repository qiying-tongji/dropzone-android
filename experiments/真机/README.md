# 真机准备与配置

[V2364A 真机补测报告与原始数据](补测-V2364A-20270101/README.md) · 组件消融、端侧性能与 Agent 预检

## 1. 选择设备与数据

PowerShell 使用 JDK 17、项目要求的 Android SDK、adb、Python 3.10 以上。开启 USB 调试并解锁授权。只对指定手机操作。系统未识别手机、签名不一致或空间不足时停止。不要卸载已有应用或清空资料。

~~~powershell
adb devices -l
$sn = Read-Host '输入真机序列号'
adb -s $sn shell getprop ro.product.model
adb -s $sn shell df -h /data
$env:DZ_LIFESTYLE = 'contrast'
python -m pip install -r scripts/poc/lifestyle/requirements.txt
python scripts/poc/lifestyle/prepare.py
python scripts/poc/lifestyle/test_lifestyle.py
~~~

公开版 320 张、92 题，检索跑 87 题。私有版需本地 real/ 原图和 private/ 清单齐全，改为 private 后重做准备，355 张、132 题，检索跑 127 题。两版各有 5 条追问仅用于 Agent。人工只确认优先题且接受默认选项，version.json 列明范围。私有版仅将截图专项 40 题记为已确认，公开图库的空答案不自动推及新增图片。pending 不计分。两版总分分母不同。

## 2. 构建和安装

用同一工作区生成主包和测试包。安装会更新已有同签名应用并中断正在运行的界面，先保存编辑。签名冲突时用原签名重新构建。

~~~powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
adb -s $sn install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s $sn install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
~~~

打开 DropZone，按实验准备本地模型，关闭云端增强，等待已有后台建索引任务完成。模型版本见 [ModelCatalog](../../app/src/main/java/com/bitocean/dropzone/ai/ModelArtifacts.kt)。EmbeddingGemma 2 权重约 388 MB，Gemma 4 E2B 约 2.48 GB，运行内存另测。能力检查未通过就记录“不支持”。模型就绪后可断网。

## 3. 验证通路

~~~powershell
$runner = 'scripts/poc/lifestyle/run.py'
python $runner --serial $sn --physical --mode field --smoke
python $runner --serial $sn --physical --mode hybrid --smoke
~~~

检查两次均显示 4 张和 errors 0。冒烟不计分。[运行脚本](../../scripts/poc/lifestyle/run.py) 将不含答案的图片和问题传至应用私有目录。[Android 入口](../../app/src/androidTest/java/com/bitocean/dropzone/LifestylePocTest.kt) 使用隔离数据库和会话。固定日期、直接解码 JPEG，绕过相册导入和页面展示。运行中保持 USB 连接，避免休眠。异常断连可能留下该次随机目录，先核对日志，不清空应用。

## 4. 每次保存环境

- 记录打印的 dev/lifestyle/运行编号。meta.json 自动记录机型、SoC、Android/API、ABI、系统总内存、CPU 范围、分辨率、两份 APK 摘要与输入指纹。手工补充厂商系统版本、测试日期、剩余空间、电量、充电和省电状态、初始温度、构建提交及未提交变更。不要上传设备序列号。
- output.jsonl 首行记录索引耗时和覆盖率，随后是逐题耗时与命中。首次任务含读图和初始化，未单独计量模型加载。details.csv、summary.json 由 [评分脚本](../../scripts/poc/lifestyle/score.py) 生成。相同设备、版本、模型和题库才可成对比较。不同手机分表。
- 各实验命令沿用当前窗口的 $sn、$runner 和数据版本。原始结果只放 dev，脱敏后将汇总与配置写入相应 results。
