# RH-20261218-0002 窗口诊断（机器事实 + 建议）

结论：**USABLE_WITH_CAVEATS**

- sysbench 窗口 45s（45000 ms）；DDL 偏移 10146→36573 ms；DDL 结束在负载窗口
- 服务端差分 QPS 采样 44 点（2018→45026 ms）；DDL 结束后 9 点，负载窗口结束后 1 点
- 窗口结束后的采样 QPS：min=1296.55 max=1296.55（无 sysbench 客户端压力，这些点若进入谷底/恢复计算会把跌幅推向 ~100% 并污染恢复判据）
- R1（父报告正文）恢复：recovered=False recoverySeconds=None；跌幅 dropPct=45 谷底 troughQps=904.19 基线 baselineQps=1645
- 三轮 drop/recovery/status：RH-20261218-0002-R1: drop=45, rec=None, SUCCEEDED；RH-20261218-0002-R2: drop=47.3, rec=1.8, SUCCEEDED；RH-20261218-0002-R3: drop=51.5, rec=1.8, SUCCEEDED
- R1 恢复检测器未给出 recoverySeconds（连续点/阈值判据未满足，前端按 null 诚实显示 —）；R2/R3 恢复样本=[1.8, 1.8]，批次 recoverySeconds 统计 n=2（n<3 不评估极差）。
- R1 算法判定：actualAlgorithm=INPLACE_REBUILD judgementStatus=AVAILABLE stageEvents=22 条

## 建议
- 父报告正文取自 R1，其 recoverySeconds=null 是检测器在恢复阈值附近抖动的真实边界结果；录制与核对必须保留该 null（UI 显示 —），同时在 RepeatSummary 呈现 R2/R3=1.8s 与批次中位数，不得为了画面把 R2 的值挪用到 R1。

```json
{
  "verdict": "USABLE_WITH_CAVEATS",
  "severe": [],
  "warnings": [
    "PARENT_R1_RECOVERY_NULL_BUT_BATCH_HAS_SAMPLES"
  ],
  "lines": [
    "sysbench 窗口 45s（45000 ms）；DDL 偏移 10146→36573 ms；DDL 结束在负载窗口",
    "服务端差分 QPS 采样 44 点（2018→45026 ms）；DDL 结束后 9 点，负载窗口结束后 1 点",
    "窗口结束后的采样 QPS：min=1296.55 max=1296.55（无 sysbench 客户端压力，这些点若进入谷底/恢复计算会把跌幅推向 ~100% 并污染恢复判据）",
    "R1（父报告正文）恢复：recovered=False recoverySeconds=None；跌幅 dropPct=45 谷底 troughQps=904.19 基线 baselineQps=1645",
    "三轮 drop/recovery/status：RH-20261218-0002-R1: drop=45, rec=None, SUCCEEDED；RH-20261218-0002-R2: drop=47.3, rec=1.8, SUCCEEDED；RH-20261218-0002-R3: drop=51.5, rec=1.8, SUCCEEDED",
    "R1 恢复检测器未给出 recoverySeconds（连续点/阈值判据未满足，前端按 null 诚实显示 —）；R2/R3 恢复样本=[1.8, 1.8]，批次 recoverySeconds 统计 n=2（n<3 不评估极差）。",
    "R1 算法判定：actualAlgorithm=INPLACE_REBUILD judgementStatus=AVAILABLE stageEvents=22 条"
  ],
  "advice": [
    "父报告正文取自 R1，其 recoverySeconds=null 是检测器在恢复阈值附近抖动的真实边界结果；录制与核对必须保留该 null（UI 显示 —），同时在 RepeatSummary 呈现 R2/R3=1.8s 与批次中位数，不得为了画面把 R2 的值挪用到 R1。"
  ]
}
```