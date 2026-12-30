# 01 · 合成候选的通道消融

Windows 主机，OpenJDK 17，最大 Java 堆 1 GiB。使用 [独立 Gradle 任务](../../../scripts/poc/edge/experiments.gradle) 加载项目和单测编译产物，原始文件写入 dev/experiments/edge。先运行基准再执行 [统计程序](../../../scripts/poc/edge/report_edge.py)。正式归档保持原始测量，复跑耗时会随主机状态变化。

[RouteBench.java](../../../scripts/poc/edge/RouteBench.java) 使用种子 20261219，200 个问题，每题 200 个候选中一个目标。按预设概率生成字段与描述命中，使用二维合成向量，切换单路、融合、拼接等七种方案。

~~~powershell
.\gradlew.bat -I scripts/poc/edge/experiments.gradle :app:edgeExperiments -ProutesOnly
python scripts/poc/edge/report_edge.py
~~~

[明细](results/10-routes.csv) 与 [汇总](results/10-route-summary.csv) 显示全通道 RRF 为 151/200，拼接为 145/200。增量取决于预设分布，真实模型贡献由真机实验 03 验证。
