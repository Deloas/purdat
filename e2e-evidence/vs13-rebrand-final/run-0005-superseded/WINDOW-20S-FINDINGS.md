# VS-9 20s 窗口诊断（机器事实 + 建议）

结论：**VALID**

- sysbench 窗口 45s（45000 ms）；DDL 偏移 10124→36317 ms；DDL 结束在负载窗口
- 服务端差分 QPS 采样 45 点（2014→46024 ms）；DDL 结束后 10 点，负载窗口结束后 2 点
- 窗口结束后的采样 QPS：min=1154.46 max=1379.86（无 sysbench 客户端压力，这些点若进入谷底/恢复计算会把跌幅推向 ~100% 并污染恢复判据）
- R1（父报告正文）恢复：recovered=True recoverySeconds=1.7；跌幅 dropPct=48.4 谷底 troughQps=855.43 基线 baselineQps=1656.6
- 三轮 drop/recovery/status：RH-20261218-0005-R1: drop=48.4, rec=1.7, SUCCEEDED；RH-20261218-0005-R2: drop=44.1, rec=1.8, SUCCEEDED；RH-20261218-0005-R3: drop=39.7, rec=1.3, SUCCEEDED
- R1 算法判定：actualAlgorithm=INPLACE_REBUILD judgementStatus=AVAILABLE stageEvents=22 条

```json
{
  "verdict": "VALID",
  "severe": [],
  "warnings": [],
  "lines": [
    "sysbench 窗口 45s（45000 ms）；DDL 偏移 10124→36317 ms；DDL 结束在负载窗口",
    "服务端差分 QPS 采样 45 点（2014→46024 ms）；DDL 结束后 10 点，负载窗口结束后 2 点",
    "窗口结束后的采样 QPS：min=1154.46 max=1379.86（无 sysbench 客户端压力，这些点若进入谷底/恢复计算会把跌幅推向 ~100% 并污染恢复判据）",
    "R1（父报告正文）恢复：recovered=True recoverySeconds=1.7；跌幅 dropPct=48.4 谷底 troughQps=855.43 基线 baselineQps=1656.6",
    "三轮 drop/recovery/status：RH-20261218-0005-R1: drop=48.4, rec=1.7, SUCCEEDED；RH-20261218-0005-R2: drop=44.1, rec=1.8, SUCCEEDED；RH-20261218-0005-R3: drop=39.7, rec=1.3, SUCCEEDED",
    "R1 算法判定：actualAlgorithm=INPLACE_REBUILD judgementStatus=AVAILABLE stageEvents=22 条"
  ],
  "advice": []
}
```