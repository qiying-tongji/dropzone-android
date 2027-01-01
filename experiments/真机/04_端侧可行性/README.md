# 04 · 端侧可行性（阶段 22）

按 [真机配置](../README.md) 准备设备。沿用 [运行脚本](../../../scripts/poc/lifestyle/run.py) 和 [Android 测试入口](../../../app/src/androidTest/java/com/bitocean/dropzone/LifestylePocTest.kt)。[V2364A 局部采样，完整测试待补](results/README.md)。

同机同亮度、供电及后台状态。每种模式至少三轮，变换运行顺序，待温度恢复再开始。先记录应用空闲基线。另开一个 PowerShell 窗口，重新赋值 $sn。使用 [性能采样器](../../../scripts/poc/edge/perf.py) 读取主进程内存与电池温度。

~~~powershell
python scripts/poc/edge/perf.py --serial $sn --case idle --round 1 --seconds 60
python scripts/poc/edge/perf.py --serial $sn --case semantic --round 1 --seconds 600
~~~

1. 空闲基线先打开应用。测负载时在主窗口启动 01、03 或 05 对应命令，待 instrumentation 已启动再在采样窗口运行脚本，按提示回车开始和结束。避免将进程重启前后的读数合并。field、semantic、describe、assistant 分别对应 field、hybrid、vlm、agent。最长单窗 900 秒，更长任务需分段并标明未覆盖区间。
2. dev/lifestyle/runs 下的 JSONL 末行包含有效样本数、峰值 PSS、最低可用内存和电池温差。采样间隔约 2 秒，可能漏掉短峰值。核对 pid_changed、first_pid_changed 和采样错误，零有效样本作废。电池温度不能替代 CPU 温度。
3. 从 [真机汇总](../../../scripts/poc/lifestyle/report.py) 提取每分钟图片数、成功查询 P50/P95、失败数。另看 output.jsonl 首行的 ocr_and_store_ms、first_job_ms、total_job_ms。索引含解码、OCR、标签、写库和所选模型任务。第一项任务时间只反映首次调用开销。单独测量权重加载需另加计时。
4. 分设备列出每轮结果与中位数。对照空闲和负载，注明实际完成率、崩溃、降级和是否持续发热。单机结果只代表该设备。
