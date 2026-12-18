# VS-7 画面数值 × 报告 JSON 核对表（RH-20261218-0018，修复后重录版）

- 生成时间（UTC）：2026-12-18T07:04:00.781289+00:00
- 核对结果：**48/48 PASS**；浏览器 console/pageerror：0 条
- 画面文本由 Playwright 从真实 DOM 采集（`facts.json`），JSON 为 `GET /api/runs/RH-20261218-0018` 原始响应（`RH-20261218-0018.json`）。
- 匹配方式：数字按 zh-CN 格式化归一化（去千分位逗号、U+2212 负号）后比对，允许格式化容差；标注类条目要求逐字格式一致。

| # | 核对项 | JSON 字段 | JSON 值 | 画面来源 | 画面摘录 | 结果 |
|---|---|---|---|---|---|---|
| 1 | 运行终态 | `status` | `SUCCEEDED` | 运行页跳转 + 报告 hero | REHEARSAL REPORT · RH-20261218-0018 SUCCEEDED  「orders」表 FORCE 重建  DDL 已执行（客户端耗时 28767 ms）。QPS 从 1298.7 掉到 615.54（-52.6% | PASS |
| 2 | 恢复标记 | `report.workloadImpact.recovered` | `True` | 指标行「恢复用时」/ 曲线恢复标注 | 谷底 615.54 · -52.6% \| 3.0 s 恢复 | PASS |
| 3 | 提交体 durationS | `POST /api/runs scenario.workload.durationS` | `45` | 03-workload-enabled 面板 #wl-duration | 45 | PASS |
| 4 | 提交体 warmupS | `scenario.workload.warmupS` | `10` | #wl-warmup | 10 | PASS |
| 5 | 提交体 threads | `scenario.workload.threads` | `8` | #wl-threads | 8 | PASS |
| 6 | 提交体 script | `scenario.workload.script` | `orders_read_write` | .wl-fixed 固定协议参数 | script=orders_read_write · exp3.orders · interval=1s · seed=42 | PASS |
| 7 | QPS 跌幅（指标卡） | `workloadImpact.dropPct` | `52.6` | .metric--drop | QPS 跌幅 · 服务端差分 52.6% 基线 1298.70 → 谷底 615.54 QPS 恢复用时 3.0s DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90% QPS 谷底 615.54 约为基线的 47.4% DDL 客户端等待 28.77 s 锁等待上限 30 s · 锁已获得 | PASS |
| 8 | 基线 QPS（指标卡 sub） | `workloadImpact.baselineQps` | `1298.7` | .metric--drop .metric__sub | QPS 跌幅 · 服务端差分 52.6% 基线 1298.70 → 谷底 615.54 QPS 恢复用时 3.0s DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90% QPS 谷底 615.54 约为基线的 47.4% DDL 客户端等待 28.77 s 锁等待上限 30 s · 锁已获得 | PASS |
| 9 | 谷底 QPS（指标卡 + 曲线标注） | `workloadImpact.troughQps` | `615.54` | .metric--support / .chart-anno--accent | QPS 跌幅 · 服务端差分 52.6% 基线 1298.70 → 谷底 615.54 QPS 恢复用时 3.0s DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90% QPS 谷底 615.54 约为基线的 47.4% DDL 客户端等待 28.77 s 锁等待上限 30 s · 锁已获得 \|\| 谷底 615.54 · -52.6% \| 3.0 s 恢复 | PASS |
| 10 | 曲线谷底标注文本 | `troughQps + dropPct 格式化` | `谷底 615.54 · -52.6%` | SVG text.chart-anno--accent | 谷底 615.54 · -52.6% \| 3.0 s 恢复 | PASS |
| 11 | 恢复用时（指标卡） | `workloadImpact.recoverySeconds` | `3.0` | .metric--recovery | QPS 跌幅 · 服务端差分 52.6% 基线 1298.70 → 谷底 615.54 QPS 恢复用时 3.0s DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90% QPS 谷底 615.54 约为基线的 47.4% DDL 客户端等待 28.77 s 锁等待上限 30 s · 锁已获得 | PASS |
| 12 | 曲线恢复标注文本 | `recoverySeconds 格式化` | `3.0 s 恢复` | SVG text.chart-anno--ok | 谷底 615.54 · -52.6% \| 3.0 s 恢复 | PASS |
| 13 | 恢复判据原文 | `workloadImpact.recoveryCriterion` | `DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90%` | .metric--recovery .metric__sub + #sec-impact .dgrid | QPS 跌幅 · 服务端差分 52.6% 基线 1298.70 → 谷底 615.54 QPS 恢复用时 3.0s DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90% QPS 谷底 615.54 约为基线的 47.4% DDL 客户端等待 28.77 s 锁等待上限 30 s · 锁已获得 \|\| 负载镜像 / 脚本 severalnines/sysbench:latest orders_read_write 线程 / 时长 / 预热 8 线程 · 45 s  | PASS |
| 14 | DDL 窗口标注（end-start） | `ddlEndOffsetMs-ddlStartOffsetMs` | `28.8` | SVG text.chart-ddl-label | DDL 窗口 28.8 s | PASS |
| 15 | DDL 客户端等待 | `workloadImpact.ddlWaitedClientMs` | `28767 ms（画面 28.77 s）` | .metric--support 第 4 卡 .metric__value（fmtMs） | QPS 跌幅 · 服务端差分 52.6% 基线 1298.70 → 谷底 615.54 QPS 恢复用时 3.0s DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90% QPS 谷底 615.54 约为基线的 47.4% DDL 客户端等待 28.77 s 锁等待上限 30 s · 锁已获得 | PASS |
| 16 | MDL 排队峰值 | `workloadImpact.peakMdlPending` | `0` | .peak-row + MDL 子图 aria-label | 11 峰值连接 11 运行线程峰值 0 MDL 排队峰值 0 锁等待峰值 | PASS |
| 17 | sysbench 版本 | `workloadImpact.sysbenchVersion` | `1.0.17` | #sec-impact .section-aside（+ client tab 口径注记） | 服务端口径：SHOW GLOBAL STATUS 差分 QPS=Δ(Com_select+Com_insert+Com_update+Com_delete+Com_replace)，TPS=Δ(Com_commit+Com_rollback)，采样间隔 1 s；与 sysbench 客户端 QPS 统计口径不同，二者不可互换。 03 / WORKLOAD IMPACT QPS 掉点、恢复曲线与 MDL 排队峰值 负载源 SYSBENCH · sysbench 1.0.17 负 | PASS |
| 18 | 全程 P99（P99 tab 口径注记） | `workloadImpact.p99WholeRunMs` | `68.05 ms（画面 68.0 ms）` | .chart-subtitle（P99 延迟 tab，见 09c-impact-p99.png） | 延迟口径：sysbench 每秒桶的 P99（ms）；整轮 P99 68.1 ms 来自 sysbench 末段显式统计行（非直方图近似；P95 才是直方图近似）。 | PASS |
| 19 | 线程/时长/预热/间隔 dgrid | `threads/durationS/warmupS/reportIntervalS` | `8/45/10/1` | #sec-impact .dgrid | 负载镜像 / 脚本 severalnines/sysbench:latest orders_read_write 线程 / 时长 / 预热 8 线程 · 45 s · 预热 10 s · 间隔 1 s 目标表 / 规模 exp3.orders · 100000 行 · seed 42 DDL 偏移（相对负载起点） start 10.20 s / end 38.98 s 锁获取 已获得 MDL上限 30 s 恢复判据 DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 | PASS |
| 20 | 指纹完整标记 | `workloadImpact.fingerprint.complete` | `True` | #sec-environment 指纹 callout | 附录 / ENVIRONMENT & INTEGRITY 环境指纹、克隆校验与报告产物 性能数字必须与六要素环境指纹同屏（AGENTS 规则 2）；缺字段时显式列出，不得声称“实测完整”。 MySQL 版本 8.0.46 · MySQL Community Server - GPL innodb_buffer_pool_size 512.00 MB innodb_flush_method fsync innodb_io_capacity 200 磁盘类型 / 取证 docke | PASS |
| 21 | 指纹并发度 | `fingerprint.concurrency ?? threads` | `8` | #sec-environment | 附录 / ENVIRONMENT & INTEGRITY 环境指纹、克隆校验与报告产物 性能数字必须与六要素环境指纹同屏（AGENTS 规则 2）；缺字段时显式列出，不得声称“实测完整”。 MySQL 版本 8.0.46 · MySQL Community Server - GPL innodb_buffer_pool_size 512.00 MB innodb_flush_method fsync innodb_io_capacity 200 磁盘类型 / 取证 docke | PASS |
| 22 | 语句 #1 执行状态 | `report.statements[0].execution.status` | `APPLIED` | #sec-statements .statement | 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复制 ALTER TABLE exp3.orders FORCE 执行事实 APPLIED 客户端耗时 28.77 s 锁等待超时上限 30 s errno 无 SQLSTATE 无 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1071 → 1078 算法细分 INPLACE_REBUILD 判决纪律（H3）：TABLE_ID 变化只能 | PASS |
| 23 | 语句 #1 客户端耗时 | `statements[0].execution.elapsedClientMs` | `28767 ms（画面 28.77 s）` | .statement 执行事实 | 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复制 ALTER TABLE exp3.orders FORCE 执行事实 APPLIED 客户端耗时 28.77 s 锁等待超时上限 30 s errno 无 SQLSTATE 无 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1071 → 1078 算法细分 INPLACE_REBUILD 判决纪律（H3）：TABLE_ID 变化只能 | PASS |
| 24 | TABLE_ID 变化（只表述重建） | `statements[0].reconstruction.tableId` | `1071 → 1078` | .statement 重建判决 | 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复制 ALTER TABLE exp3.orders FORCE 执行事实 APPLIED 客户端耗时 28.77 s 锁等待超时上限 30 s errno 无 SQLSTATE 无 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1071 → 1078 算法细分 INPLACE_REBUILD 判决纪律（H3）：TABLE_ID 变化只能 | PASS |
| 25 | 重建标记 | `reconstruction.rebuilt` | `YES（画面本地化：是 · 表被重建）` | .statement「是否重建」 | 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复制 ALTER TABLE exp3.orders FORCE 执行事实 APPLIED 客户端耗时 28.77 s 锁等待超时上限 30 s errno 无 SQLSTATE 无 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1071 → 1078 算法细分 INPLACE_REBUILD 判决纪律（H3）：TABLE_ID 变化只能 | PASS |
| 26 | 算法细分 actualAlgorithm（修复后正例） | `reconstruction.actualAlgorithm` | `INPLACE_REBUILD` | .statement 重建判决「算法细分」药丸（10-statement.png / 10b-algo-stage.png） | 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1071 → 1078 算法细分 INPLACE_REBUILD 判决纪律（H3）：TABLE_ID 变化只能表述为「表被重建了」；在缺少 stage 序列时，不得据此判定 COPY 或 INPLACE。算法结论只来自 stage 序列与下方探针返回的 errno、服务端 message。 | PASS |
| 27 | 判决状态 judgementStatus | `reconstruction.judgementStatus` | `AVAILABLE` | .statement 重建判决（AVAILABLE 时不得出现「判定不可用」） | 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1071 → 1078 算法细分 INPLACE_REBUILD 判决纪律（H3）：TABLE_ID 变化只能表述为「表被重建了」；在缺少 stage 序列时，不得据此判定 COPY 或 INPLACE。算法结论只来自 stage 序列与下方探针返回的 errno、服务端 message。 | PASS |
| 28 | stage 序列条数（展开 DOM vs JSON） | `reconstruction.stageEvents.length` | `19` | details.stage-seq[open] .stage-seq__item 数量（10b/10c/10d 关键帧） | expanded=True；summary=展开完整 stage 序列（19 条）；uiCount=19 | PASS |
| 29 | stage 条目 #01 | `reconstruction.stageEvents[0]` | `stage/sql/altering table` | .stage-seq__item:nth-of-type(1) .stage-seq__name（10d-stage-full.png） | stage/sql/altering table | PASS |
| 30 | stage 条目 #02 | `reconstruction.stageEvents[1]` | `stage/innodb/alter table (read PK and internal sort)` | .stage-seq__item:nth-of-type(2) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (read PK and internal sort) | PASS |
| 31 | stage 条目 #03 | `reconstruction.stageEvents[2]` | `stage/innodb/alter table (read PK and internal sort)` | .stage-seq__item:nth-of-type(3) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (read PK and internal sort) | PASS |
| 32 | stage 条目 #04 | `reconstruction.stageEvents[3]` | `stage/innodb/alter table (read PK and internal sort)` | .stage-seq__item:nth-of-type(4) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (read PK and internal sort) | PASS |
| 33 | stage 条目 #05 | `reconstruction.stageEvents[4]` | `stage/innodb/alter table (read PK and internal sort)` | .stage-seq__item:nth-of-type(5) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (read PK and internal sort) | PASS |
| 34 | stage 条目 #06 | `reconstruction.stageEvents[5]` | `stage/innodb/alter table (merge sort)` | .stage-seq__item:nth-of-type(6) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (merge sort) | PASS |
| 35 | stage 条目 #07 | `reconstruction.stageEvents[6]` | `stage/innodb/alter table (merge sort)` | .stage-seq__item:nth-of-type(7) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (merge sort) | PASS |
| 36 | stage 条目 #08 | `reconstruction.stageEvents[7]` | `stage/innodb/alter table (insert)` | .stage-seq__item:nth-of-type(8) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (insert) | PASS |
| 37 | stage 条目 #09 | `reconstruction.stageEvents[8]` | `stage/innodb/alter table (merge sort)` | .stage-seq__item:nth-of-type(9) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (merge sort) | PASS |
| 38 | stage 条目 #10 | `reconstruction.stageEvents[9]` | `stage/innodb/alter table (insert)` | .stage-seq__item:nth-of-type(10) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (insert) | PASS |
| 39 | stage 条目 #11 | `reconstruction.stageEvents[10]` | `stage/innodb/alter table (end)` | .stage-seq__item:nth-of-type(11) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (end) | PASS |
| 40 | stage 条目 #12 | `reconstruction.stageEvents[11]` | `stage/innodb/alter table (end)` | .stage-seq__item:nth-of-type(12) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (end) | PASS |
| 41 | stage 条目 #13 | `reconstruction.stageEvents[12]` | `stage/innodb/alter table (end)` | .stage-seq__item:nth-of-type(13) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (end) | PASS |
| 42 | stage 条目 #14 | `reconstruction.stageEvents[13]` | `stage/innodb/alter table (end)` | .stage-seq__item:nth-of-type(14) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (end) | PASS |
| 43 | stage 条目 #15 | `reconstruction.stageEvents[14]` | `stage/innodb/alter table (log apply table)` | .stage-seq__item:nth-of-type(15) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (log apply table) | PASS |
| 44 | stage 条目 #16 | `reconstruction.stageEvents[15]` | `stage/sql/altering table` | .stage-seq__item:nth-of-type(16) .stage-seq__name（10d-stage-full.png） | stage/sql/altering table | PASS |
| 45 | stage 条目 #17 | `reconstruction.stageEvents[16]` | `stage/sql/committing alter table to storage engine` | .stage-seq__item:nth-of-type(17) .stage-seq__name（10d-stage-full.png） | stage/sql/committing alter table to storage engine | PASS |
| 46 | stage 条目 #18 | `reconstruction.stageEvents[17]` | `stage/innodb/alter table (end)` | .stage-seq__item:nth-of-type(18) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (end) | PASS |
| 47 | stage 条目 #19 | `reconstruction.stageEvents[18]` | `stage/innodb/alter table (log apply table)` | .stage-seq__item:nth-of-type(19) .stage-seq__name（10d-stage-full.png） | stage/innodb/alter table (log apply table) | PASS |
| 48 | stage 序列逐条同序一致 | `reconstruction.stageEvents` | `19 条全等且顺序一致` | facts.stageSequence.items（按 DOM 顺序采集） | ALL_19_MATCH | PASS |

## 独立复算（Python 直接读 `series[]`，不经过前端）

```json
{
  "seriesMinQps": 615.54,
  "seriesMinOffsetMs": 31015,
  "troughQpsMatches": true,
  "dropPctRecomputed": 52.6,
  "dropPctMatches": true,
  "recoveryFirstPointOffsetMs": 42020,
  "recoverySecondsRecomputedFromDdlEnd": 3.0,
  "recoverySecondsJson": 3.0,
  "recoveryWithin2s": true
}
```

## 诚实口径备注

- 本次 `peakMdlPending=0`、`peakLockWaits=0`：MDL 排队峰值为 0，塌陷来自 FORCE 重建窗口的资源竞争与 DDL 执行本身，**不是 MDL 排队**；画面「两个时间口径」文案在 MDL 峰值为 0 时明确这样表述，不得写成「主要为 MDL 排队」。
- 恢复判据唯一事实源：`DDL 结束后 QPS 连续 3 个 1s 采样点 ≥ 基线 90%`；前端恢复线百分比/连续点数均从该字符串解析，无前端硬编码。
- 环境指纹完整度 `fingerprint.complete=True`，并发度 `8`（= sysbench threads）。
- 语句 #1 `reconstruction.actualAlgorithm=INPLACE_REBUILD`、`judgementStatus=AVAILABLE`、`stageEvents=19` 条（StageEvidenceWatcher 100ms 旁路轮询累积 + history_long 合并去重；DOM 逐条核对见上表与 `facts.json -> stageSequence`，关键帧 `10b/10c/10d`）：算法细分显示具体算法药丸；TABLE_ID 1071→1078 仍只表述「表被重建了」，COPY/INPLACE_REBUILD 结论来自 stage 序列与探针返回，不由 TABLE_ID 变化反推（H3）。
- 关键帧：`10-statement.png`（语句卡与算法药丸）、`10b-algo-stage.png`（INPLACE_REBUILD 药丸与展开序列同框）、`10c-stage-tail.png`（序列尾部与采集口径脚注）、`10d-stage-full.png`（整段序列元素截图，全条目物证）；另补采 `09b-impact-client.png`（客户端 QPS 口径 + sysbench 版本注记）、`09c-impact-p99.png`（P99 延迟口径）。
