# VS-9 20s 窗口诊断（机器事实 + 建议）

结论：**VALID**

- sysbench 窗口 45s（45000 ms）；DDL 偏移 10122→36578 ms；DDL 结束在负载窗口
- 服务端差分 QPS 采样 44 点（2013→45012 ms）；DDL 结束后 9 点，负载窗口结束后 1 点
- 窗口结束后的采样 QPS：min=1383.15 max=1383.15（无 sysbench 客户端压力，这些点若进入谷底/恢复计算会把跌幅推向 ~100% 并污染恢复判据）
- R1（父报告正文）恢复：recovered=True recoverySeconds=1.4；跌幅 dropPct=40.7 谷底 troughQps=979.21 基线 baselineQps=1651.39
- 三轮 drop/recovery/status：RH-20261218-0006-R1: drop=40.7, rec=1.4, SUCCEEDED；RH-20261218-0006-R2: drop=46.5, rec=1.2, SUCCEEDED；RH-20261218-0006-R3: drop=40.5, rec=1.5, SUCCEEDED
- R1 算法判定：actualAlgorithm=INPLACE_REBUILD judgementStatus=AVAILABLE stageEvents=18 条

```json
{
  "verdict": "VALID",
  "severe": [],
  "warnings": [],
  "lines": [
    "sysbench 窗口 45s（45000 ms）；DDL 偏移 10122→36578 ms；DDL 结束在负载窗口",
    "服务端差分 QPS 采样 44 点（2013→45012 ms）；DDL 结束后 9 点，负载窗口结束后 1 点",
    "窗口结束后的采样 QPS：min=1383.15 max=1383.15（无 sysbench 客户端压力，这些点若进入谷底/恢复计算会把跌幅推向 ~100% 并污染恢复判据）",
    "R1（父报告正文）恢复：recovered=True recoverySeconds=1.4；跌幅 dropPct=40.7 谷底 troughQps=979.21 基线 baselineQps=1651.39",
    "三轮 drop/recovery/status：RH-20261218-0006-R1: drop=40.7, rec=1.4, SUCCEEDED；RH-20261218-0006-R2: drop=46.5, rec=1.2, SUCCEEDED；RH-20261218-0006-R3: drop=40.5, rec=1.5, SUCCEEDED",
    "R1 算法判定：actualAlgorithm=INPLACE_REBUILD judgementStatus=AVAILABLE stageEvents=18 条"
  ],
  "advice": []
}
```