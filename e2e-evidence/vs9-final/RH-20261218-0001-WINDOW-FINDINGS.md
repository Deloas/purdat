# RH-20261218-0001 窗口诊断（机器事实 + 建议）

结论：**INVALID_FOR_DEMO**

- sysbench 窗口 20s（20000 ms）；DDL 偏移 10136→31147 ms；DDL 结束**超出**负载窗口（超出 11147 ms）——负载在 DDL 完成前结束
- 服务端差分 QPS 采样 30 点（2015→31016 ms）；DDL 结束后 0 点，负载窗口结束后 12 点
- 窗口结束后的采样 QPS：min=19.90 max=1099.00（无 sysbench 客户端压力，这些点若进入谷底/恢复计算会把跌幅推向 ~100% 并污染恢复判据）
- R1（父报告正文）恢复：recovered=False recoverySeconds=None；跌幅 dropPct=98.7 谷底 troughQps=19.9 基线 baselineQps=1587.41
- 三轮 drop/recovery/status：RH-20261218-0001-R1: drop=98.7, rec=None, SUCCEEDED；RH-20261218-0001-R2: drop=98.8, rec=None, SUCCEEDED；RH-20261218-0001-R3: drop=98.8, rec=None, SUCCEEDED
- R1 算法判定：actualAlgorithm=INPLACE_REBUILD judgementStatus=AVAILABLE stageEvents=30 条

## 建议
- 20s 总窗口（含 10s warmup）短于 FORCE 重建实测约 26-29s 的 DDL 等待，sysbench 在 DDL 完成前退出，恢复观察缺失/被空闲点污染。建议把 durationS 放宽到 45（warmupS=10 不变，VS-7 RH-20261218-0018 已验证可完整覆盖 28.8s DDL 窗口 + 恢复），或换更短的 DDL 类型（但不得为画面挑选或篡改数据）。

```json
{
  "verdict": "INVALID_FOR_DEMO",
  "severe": [
    "DDL_END_AFTER_WORKLOAD_WINDOW",
    "RECOVERY_NOT_OBSERVED"
  ],
  "warnings": [],
  "lines": [
    "sysbench 窗口 20s（20000 ms）；DDL 偏移 10136→31147 ms；DDL 结束**超出**负载窗口（超出 11147 ms）——负载在 DDL 完成前结束",
    "服务端差分 QPS 采样 30 点（2015→31016 ms）；DDL 结束后 0 点，负载窗口结束后 12 点",
    "窗口结束后的采样 QPS：min=19.90 max=1099.00（无 sysbench 客户端压力，这些点若进入谷底/恢复计算会把跌幅推向 ~100% 并污染恢复判据）",
    "R1（父报告正文）恢复：recovered=False recoverySeconds=None；跌幅 dropPct=98.7 谷底 troughQps=19.9 基线 baselineQps=1587.41",
    "三轮 drop/recovery/status：RH-20261218-0001-R1: drop=98.7, rec=None, SUCCEEDED；RH-20261218-0001-R2: drop=98.8, rec=None, SUCCEEDED；RH-20261218-0001-R3: drop=98.8, rec=None, SUCCEEDED",
    "R1 算法判定：actualAlgorithm=INPLACE_REBUILD judgementStatus=AVAILABLE stageEvents=30 条"
  ],
  "advice": [
    "20s 总窗口（含 10s warmup）短于 FORCE 重建实测约 26-29s 的 DDL 等待，sysbench 在 DDL 完成前退出，恢复观察缺失/被空闲点污染。建议把 durationS 放宽到 45（warmupS=10 不变，VS-7 RH-20261218-0018 已验证可完整覆盖 28.8s DDL 窗口 + 恢复），或换更短的 DDL 类型（但不得为画面挑选或篡改数据）。"
  ]
}
```