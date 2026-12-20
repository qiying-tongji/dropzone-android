# PoC 评价

fixtures.json 是人工编写的文字及识别结果标注，共 8 条资料、6 个查询。ID 为评价用逻辑 ID。样本不含照片，不能用于声称视觉模型准确率。

## 统计程序

在仓库根目录运行

```powershell
python -m unittest discover -s scripts/poc -v
python scripts/poc/evaluate.py results.jsonl
```

results.jsonl 每行记录一次实际查询，字段格式如下。此行仅作格式示例，数字不代表实测。

```json
{"mode":"text","query_id":"q1","results":["p1","l1"],"query_ms":12}
```

mode 使用 text、ocr_labels、clip。三组应使用同一资料与查询，按实际排名记录逻辑 ID。text 仅启用原始字段，ocr_labels 加入 OCR 和标签，clip 再加入画面检索。现有应用尚无此三组实验开关和标注导入入口，需补齐后才能进行端侧对比。模型需另行安装，照片需使用有授权的固定图片并建立 ID 映射。

Recall@5 为有相关资料查询的平均召回率。p95 使用排序后向上取整的百分位。新增和丢失命中按每个查询首次运行的前五项比较。记录设备、版本、模型、索引耗时、计时边界及重复次数，保存原始 JSONL 和汇总。无相关资料查询单独统计错误命中。

## 当前验证

统计程序单元测试通过 2 项。尚无端侧实测结果，示例不计入评价。模型索引耗时、查询延迟和实际增益均待测。
