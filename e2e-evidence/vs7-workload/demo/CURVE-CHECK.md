# VS-7 曲线数值 × 报告 JSON 核对表（RH-20261218-0015）

- 生成时间（UTC）：2026-12-18T05:09:10.457412+00:00
- 核对结果：**26/26 PASS**；浏览器 console/pageerror：0 条
- 画面文本由 Playwright 从真实 DOM 采集（`facts.json`），JSON 为 `GET /api/runs/RH-20261218-0015` 原始响应（`RH-20261218-0015.json`）。
- 匹配方式：数字按 zh-CN 格式化归一化（去千分位逗号、U+2212 负号）后比对，允许格式化容差；标注类条目要求逐字格式一致。

| # | 核对项 | JSON 字段 | JSON 值 | 画面来源 | 画面摘录 | 结果 |
|---|---|---|---|---|---|---|
| 1 | 运行终态 | `status` | `SUCCEEDED` | 运行页跳转 + 报告 hero | REHEARSAL REPORT · RH-20261218-0015 SUCCEEDED  「orders」表 FORCE 重建  DDL 已执行（客户端耗时 28111 ms）。QPS 从 1252 掉到 785.07（-37.3%）， | PASS |
| 2 | 恢复标记 | `report.workloadImpact.recovered` | `True` | 指标行「恢复用时」/ 曲线恢复标注 | 谷底 785.07 · -37.3% \| 1.7 s 恢复 \| 峰值 5 | PASS |
| 3 | 提交体 durationS | `POST /api/runs scenario.workload.durationS` | `45` | 03-workload-enabled 面板 #wl-duration | 45 | PASS |
| 4 | 提交体 warmupS | `scenario.workload.warmupS` | `10` | #wl-warmup | 10 | PASS |
| 5 | 提交体 threads | `scenario.workload.threads` | `8` | #wl-threads | 8 | PASS |
| 6 | 提交体 script | `scenario.workload.script` | `orders_read_write` | .wl-fixed 固定协议参数 | script=orders_read_write · exp3.orders · interval=1s · seed=42 | PASS |
| 7 | QPS 跌幅（指标卡） | `workloadImpact.dropPct` | `37.3` | .metric--drop | QPS 跌幅 · 服务端差分 37.3% 基线 1252.00 → 谷底 785.07 QPS 恢复用时 1.7s DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90% QPS 谷底 785.07 约为基线的 62.7% DDL 客户端等待 28.11 s 锁等待上限 30 s · 锁已获得 | PASS |
| 8 | 基线 QPS（指标卡 sub） | `workloadImpact.baselineQps` | `1252.0` | .metric--drop .metric__sub | QPS 跌幅 · 服务端差分 37.3% 基线 1252.00 → 谷底 785.07 QPS 恢复用时 1.7s DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90% QPS 谷底 785.07 约为基线的 62.7% DDL 客户端等待 28.11 s 锁等待上限 30 s · 锁已获得 | PASS |
| 9 | 谷底 QPS（指标卡 + 曲线标注） | `workloadImpact.troughQps` | `785.07` | .metric--support / .chart-anno--accent | QPS 跌幅 · 服务端差分 37.3% 基线 1252.00 → 谷底 785.07 QPS 恢复用时 1.7s DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90% QPS 谷底 785.07 约为基线的 62.7% DDL 客户端等待 28.11 s 锁等待上限 30 s · 锁已获得 \|\| 谷底 785.07 · -37.3% \| 1.7 s 恢复 \| 峰值 5 | PASS |
| 10 | 曲线谷底标注文本 | `troughQps + dropPct 格式化` | `谷底 785.07 · -37.3%` | SVG text.chart-anno--accent | 谷底 785.07 · -37.3% \| 1.7 s 恢复 \| 峰值 5 | PASS |
| 11 | 恢复用时（指标卡） | `workloadImpact.recoverySeconds` | `1.7` | .metric--recovery | QPS 跌幅 · 服务端差分 37.3% 基线 1252.00 → 谷底 785.07 QPS 恢复用时 1.7s DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90% QPS 谷底 785.07 约为基线的 62.7% DDL 客户端等待 28.11 s 锁等待上限 30 s · 锁已获得 | PASS |
| 12 | 曲线恢复标注文本 | `recoverySeconds 格式化` | `1.7 s 恢复` | SVG text.chart-anno--ok | 谷底 785.07 · -37.3% \| 1.7 s 恢复 \| 峰值 5 | PASS |
| 13 | 恢复判据原文 | `workloadImpact.recoveryCriterion` | `DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90%` | .metric--recovery .metric__sub + #sec-impact .dgrid | QPS 跌幅 · 服务端差分 37.3% 基线 1252.00 → 谷底 785.07 QPS 恢复用时 1.7s DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90% QPS 谷底 785.07 约为基线的 62.7% DDL 客户端等待 28.11 s 锁等待上限 30 s · 锁已获得 \|\| 负载镜像 / 脚本 severalnines/sysbench:latest orders_read_write 线程 / 时长 / 预热 8 线程 · 45 s  | PASS |
| 14 | DDL 窗口标注（end-start） | `ddlEndOffsetMs-ddlStartOffsetMs` | `28.1` | SVG text.chart-ddl-label | DDL 窗口 28.1 s | PASS |
| 15 | DDL 客户端等待 | `workloadImpact.ddlWaitedClientMs` | `28111 ms（画面 28.11 s）` | .metric--support 第 4 卡 .metric__value（fmtMs） | QPS 跌幅 · 服务端差分 37.3% 基线 1252.00 → 谷底 785.07 QPS 恢复用时 1.7s DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90% QPS 谷底 785.07 约为基线的 62.7% DDL 客户端等待 28.11 s 锁等待上限 30 s · 锁已获得 | PASS |
| 16 | MDL 排队峰值 | `workloadImpact.peakMdlPending` | `5` | .peak-row + MDL 子图 aria-label | 10 峰值连接 11 运行线程峰值 5 MDL 排队峰值 0 锁等待峰值 | PASS |
| 17 | sysbench 版本 | `workloadImpact.sysbenchVersion` | `1.0.17` | #sec-impact .section-aside（+ client tab 口径注记） | 服务端口径：SHOW GLOBAL STATUS 差分 QPS=Δ(Com_select+Com_insert+Com_update+Com_delete+Com_replace)，TPS=Δ(Com_commit+Com_rollback)，采样间隔 1 s；与 sysbench 客户端 QPS 统计口径不同，二者不可互换。 03 / WORKLOAD IMPACT QPS 掉点、恢复曲线与 MDL 排队峰值 负载源 SYSBENCH · sysbench 1.0.17 负 | PASS |
| 18 | 全程 P99（P99 tab 口径注记） | `workloadImpact.p99WholeRunMs` | `65.65 ms（画面 65.7 ms）` | .chart-subtitle（P99 延迟 tab，见 09c-impact-p99.png） | 延迟口径：sysbench 每秒桶的 P99（ms）；整轮 P99 65.7 ms 来自 sysbench 末段显式统计行（非直方图近似；P95 才是直方图近似）。 | PASS |
| 19 | 线程/时长/预热/间隔 dgrid | `threads/durationS/warmupS/reportIntervalS` | `8/45/10/1` | #sec-impact .dgrid | 负载镜像 / 脚本 severalnines/sysbench:latest orders_read_write 线程 / 时长 / 预热 8 线程 · 45 s · 预热 10 s · 间隔 1 s 目标表 / 规模 exp3.orders · 100000 行 · seed 42 DDL 偏移（相对负载起点） start 10.17 s / end 38.29 s 锁获取 已获得 MDL上限 30 s 恢复判据 DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 | PASS |
| 20 | 指纹完整标记 | `workloadImpact.fingerprint.complete` | `True` | #sec-environment 指纹 callout | 附录 / ENVIRONMENT & INTEGRITY 环境指纹、克隆校验与报告产物 性能数字必须与六要素环境指纹同屏（AGENTS 规则 2）；缺字段时显式列出，不得声称“实测完整”。 MySQL 版本 8.0.46 · MySQL Community Server - GPL innodb_buffer_pool_size 512.00 MB innodb_flush_method fsync innodb_io_capacity 200 磁盘类型 / 取证 docke | PASS |
| 21 | 指纹并发度 | `fingerprint.concurrency ?? threads` | `8` | #sec-environment | 附录 / ENVIRONMENT & INTEGRITY 环境指纹、克隆校验与报告产物 性能数字必须与六要素环境指纹同屏（AGENTS 规则 2）；缺字段时显式列出，不得声称“实测完整”。 MySQL 版本 8.0.46 · MySQL Community Server - GPL innodb_buffer_pool_size 512.00 MB innodb_flush_method fsync innodb_io_capacity 200 磁盘类型 / 取证 docke | PASS |
| 22 | 语句 #1 执行状态 | `report.statements[0].execution.status` | `APPLIED` | #sec-statements .statement | 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复制 ALTER TABLE exp3.orders FORCE 执行事实 APPLIED 客户端耗时 28.11 s 锁等待超时上限 30 s errno 无 SQLSTATE 无 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1071 → 1078 算法细分 判定不可用 STAGE_EVIDENCE_MISSING 未采集到 stag | PASS |
| 23 | 语句 #1 客户端耗时 | `statements[0].execution.elapsedClientMs` | `28111 ms（画面 28.11 s）` | .statement 执行事实 | 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复制 ALTER TABLE exp3.orders FORCE 执行事实 APPLIED 客户端耗时 28.11 s 锁等待超时上限 30 s errno 无 SQLSTATE 无 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1071 → 1078 算法细分 判定不可用 STAGE_EVIDENCE_MISSING 未采集到 stag | PASS |
| 24 | TABLE_ID 变化（只表述重建） | `statements[0].reconstruction.tableId` | `1071 → 1078` | .statement 重建判决 | 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复制 ALTER TABLE exp3.orders FORCE 执行事实 APPLIED 客户端耗时 28.11 s 锁等待超时上限 30 s errno 无 SQLSTATE 无 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1071 → 1078 算法细分 判定不可用 STAGE_EVIDENCE_MISSING 未采集到 stag | PASS |
| 25 | 重建标记 | `reconstruction.rebuilt` | `YES（画面本地化：是 · 表被重建）` | .statement「是否重建」 | 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复制 ALTER TABLE exp3.orders FORCE 执行事实 APPLIED 客户端耗时 28.11 s 锁等待超时上限 30 s errno 无 SQLSTATE 无 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1071 → 1078 算法细分 判定不可用 STAGE_EVIDENCE_MISSING 未采集到 stag | PASS |
| 26 | H3 算法判定不可用（stage 缺失） | `reconstruction.actualAlgorithm + unavailableReasons` | `UNKNOWN / ['STAGE_EVIDENCE_MISSING']` | .statement 算法细分 + 纪律注记 | 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复制 ALTER TABLE exp3.orders FORCE 执行事实 APPLIED 客户端耗时 28.11 s 锁等待超时上限 30 s errno 无 SQLSTATE 无 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1071 → 1078 算法细分 判定不可用 STAGE_EVIDENCE_MISSING 未采集到 stag | PASS |

## 独立复算（Python 直接读 `series[]`，不经过前端）

```json
{
  "seriesMinQps": 785.07,
  "seriesMinOffsetMs": 12023,
  "troughQpsMatches": true,
  "dropPctRecomputed": 37.3,
  "dropPctMatches": true,
  "recoveryFirstPointOffsetMs": 40030,
  "recoverySecondsRecomputedFromDdlEnd": 1.7,
  "recoverySecondsJson": 1.7,
  "recoveryWithin2s": true
}
```

## 诚实口径备注

- 本次 `peakMdlPending=5`、`peakLockWaits=0`：MDL 子图确实出现排队峰值，塌陷窗口与 DDL 等待（含锁/MDL 排队 + 重建执行）同时发生；但 QPS 谷底由 FORCE 重建期资源竞争与排队共同造成，不得单因断言为「主要为 MDL 排队」。
- 恢复判据唯一事实源：`DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90%`；前端恢复线百分比/连续点数均从该字符串解析，无前端硬编码。
- 环境指纹完整度 `fingerprint.complete=True`，并发度 `8`（= sysbench threads）。
- 语句 #1 `reconstruction.actualAlgorithm=UNKNOWN`、`stageEvents` 为空：按 H3 只表述「表被重建了」（TABLE_ID 1071→1078）与探针支持矩阵，算法细分显示「判定不可用」。
- 补采关键帧：`09b-impact-client.png`（客户端 QPS 口径 + sysbench 版本注记）、`09c-impact-p99.png`（P99 延迟口径）。
