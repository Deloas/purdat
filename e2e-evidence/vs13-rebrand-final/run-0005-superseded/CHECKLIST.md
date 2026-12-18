# VS-13 新品牌定稿重录 × 画面/响应头 ↔ JSON 核对表（RH-20261218-0005，repeat=3 / durationS=45 / warmupS=10 / threads=8）

- 生成时间（UTC）：2026-12-18T13:44:47.283741+00:00
- 核对结果：**112/114 PASS**；B 段 console/pageerror：0 条；品牌巡检 console：0 条
- 成片：`videos/vs13-final-purdat-repeat3-1440.webm`，时长 **132.8s**（A 段入口+等待 21.4s + B 段报告重放 111.4s，ffmpeg concat 拼接）。
- 测量纪律：本次只提交一个 repeat=3 批次（3 个一次性独立克隆轮次，串行）；A 段录制真实 POST 与真实等待态，关闭录制浏览器不影响服务端批次；B 段是对已终态 run 的只读重放，不再产生负载。全部数字绑定本目录 `RH-20261218-0005.json` 及 R1/R2/R3 子 run JSON，未挑选、未补造；null 指标在画面以「—/未」表达并在下表保留。
- 缓存头：`cache-headers.txt` 为重启 :18080（含本轮 WebConfig 改动）后对真实路由的 curl 头断言；`/`、`/index.html`、`/report.html`、`/runs/**` 为 `no-cache`（条件请求实测 304），`/report-assets/**` 指纹资源为 `public, max-age=31536000, immutable`，`/api/**` 不加头。
- 品牌：视频与 DOM 断言均为「朴数 Purdat」卡尺量柱标一套；可见 UI 无独立旧品牌词「Rehearsal」（Java 类名/代码注释/历史证据目录中的 Rehearsal 不属于画面）。唯一可见的小写 `rehearsal-meta` 是任务明确要求保留的真实容器名（基础设施标识符，非品牌字样），入口隔离边界说明如实引用；目录导航为纯文字锚点（VS-12 去编号），无 `.toc__index`/数字前缀。
- 比对方法：zh-CN 归一化（去逗号/U+2212），允许格式化容差；repeat stats 由 record_vs9 从 attempts 原始值独立复算；入口/品牌/导航/缓存为本脚本增补的真实 DOM 与 HTTP 头采集。

## 逐项核对（含 VS-9 原有 DOM↔JSON 项与 VS-13 增补项）

| # | 核对项 | JSON/证据字段 | 期望值 | 画面/证据来源 | 摘录 | 结果 |
|---:|---|---|---|---|---|---|
| 1 | 运行终态 | `status` | `SUCCEEDED` | 01-hero | PURDAT REPORT · RH-20261218-0005 SUCCEEDED 「orders」表 FORCE 重建 DDL 已执行（客户端耗时 26188 ms）。QPS 从 1656.6 掉到 855.43（-48.4%），恢复用了 1.7 秒。 测量时刻 2026/12/18 21:42:14（+08 | **PASS** |
| 2 | measurementContext.measuredAt 带偏移 | `report.measurementContext.measuredAt` | `2026-12-18T21:42:14.4654833+08:00` | 02-comparability .cmp-item | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:42:14（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0005 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 3 | 测量时刻本地值上屏 | `measurementContext.measuredAt(转换 Asia/Shanghai)` | `2026/12/18 21:42:14` | .cmp-scope 第 1 格 | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:42:14（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0005 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 4 | 时区标识上屏 | `measurementContext.zoneId` | `Asia/Shanghai` | .cmp-scope 第 1 格后缀 | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:42:14（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0005 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 5 | 批次标识=父 runCode | `measurementContext.batchId` | `RH-20261218-0005` | .cmp-scope 第 2 格 + RepeatSummary 批次条 | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:42:14（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0005 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 6 | 父报告 parentRunCode 为空 | `measurementContext.parentRunCode` | `—` | 父报告不应出现「第 i/n 轮子 run」 | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:42:14（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0005 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 7 | repeatCount=3 | `measurementContext.repeatCount` | `3` | .cmp-scope 批次归属「共 3 轮」 | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:42:14（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0005 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 8 | 批次内可比声明（后端文案） | `measurementContext.notice` | `本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到` | .cmp-scope__notice 标题+正文 | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:42:14（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0005 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 9 | Markdown 含测量时刻与可比性节 | `report.markdown` | `35312 chars` | MarkdownRenderer appendMeasurementContext | # 朴数 Purdat · 数据库变更预演报告 RH-20261218-0005 - 编排状态：**SUCCEEDED** 结论级别：**MEASURED** 判决可用性：**AVAILABLE** - 生成时间：2026-12-18T13:39:13.704 ## 测量时刻与可比性 - 测量时刻：**2026-12-18T21:42:14.4654833+08:00**（时区 Asia/Shanghai） - 批次标识：**RH-20261218-0005**（重复测量父报 | **PASS** |
| 10 | repeat 块存在 | `report.repeatMeasurement` | `requested=3` | #sec-repeat | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 11 | 请求/完成/样本=3 | `requestedRepeats/completedRepeats/sampleCount` | `3/3/3` | .repeat__meta dgrid | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 12 | 可比性状态 | `comparabilityStatus` | `COMPARABLE` | .repeat__meta 跨轮指纹药丸 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 13 | 批次条 batchId | `repeatMeasurement.batchId` | `RH-20261218-0005` | .repeat__scope-grid 第 1 格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 14 | 批次窗口起止上屏 | `batchStartedAt/batchFinishedAt` | `2026-12-18T21:39:13.667+08:00 -> 2026-12-18T21:42:14.4629394+08:00` | .repeat__scope-grid 第 2 格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 15 | 批次时区上屏 | `repeatMeasurement.zoneId` | `Asia/Shanghai` | .repeat__scope-grid 第 3 格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 16 | 批次声明上屏 | `repeatMeasurement.comparabilityNotice` | `本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负` | .repeat__scope-notice | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 17 | 原始观测行数=3 | `repeatMeasurement.attempts.length` | `3` | .repeat__block 第 1 张表 tbody tr | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 18 | 原始行 RH-20261218-0005-R1 | `attempts[].runCode/status` | `RH-20261218-0005-R1/SUCCEEDED` | 原始观测表前 3 列 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 19 | 测量时刻 RH-20261218-0005-R1 | `attempts[].measuredAt` | `2026-12-18T21:40:16.6145006+08:00` | 原始观测表「测量时刻」列 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 20 | 原始行 RH-20261218-0005-R2 | `attempts[].runCode/status` | `RH-20261218-0005-R2/SUCCEEDED` | 原始观测表前 3 列 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 21 | 测量时刻 RH-20261218-0005-R2 | `attempts[].measuredAt` | `2026-12-18T21:41:15.8209136+08:00` | 原始观测表「测量时刻」列 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 22 | 原始行 RH-20261218-0005-R3 | `attempts[].runCode/status` | `RH-20261218-0005-R3/SUCCEEDED` | 原始观测表前 3 列 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 23 | 测量时刻 RH-20261218-0005-R3 | `attempts[].measuredAt` | `2026-12-18T21:42:14.4624059+08:00` | 原始观测表「测量时刻」列 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 24 | stats.dropPct 后端值=独立复算 | `stats.dropPct` | `{'n': 3, 'median': 44.1, 'min': 39.7, 'max': 48.4, 'range': 8.7}` | verify-repeat-stats 口径 | {"metric": "dropPct" "n": 3 "median": 44.1 "min": 39.7 "max": 48.4 "range": 8.7 "sampleStddev": 4.3501 "dispersionAssessed": true "note": null} | **PASS** |
| 25 | stats.dropPct 中位数/极差上屏 | `stats.dropPct.median/range` | `median=44.1 range=8.7` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 26 | stats.baselineQps 后端值=独立复算 | `stats.baselineQps` | `{'n': 3, 'median': 1651.56, 'min': 1594.97, 'max': 1656.6, 'range': 61.63}` | verify-repeat-stats 口径 | {"metric": "baselineQps" "n": 3 "median": 1651.56 "min": 1594.97 "max": 1656.6 "range": 61.63 "sampleStddev": 34.2201 "dispersionAssessed": true "note": null} | **PASS** |
| 27 | stats.baselineQps 中位数/极差上屏 | `stats.baselineQps.median/range` | `median=1651.56 range=61.63` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 28 | stats.troughQps 后端值=独立复算 | `stats.troughQps` | `{'n': 3, 'median': 892.29, 'min': 855.43, 'max': 996.0, 'range': 140.57}` | verify-repeat-stats 口径 | {"metric": "troughQps" "n": 3 "median": 892.29 "min": 855.43 "max": 996 "range": 140.57 "sampleStddev": 72.8862 "dispersionAssessed": true "note": null} | **PASS** |
| 29 | stats.troughQps 中位数/极差上屏 | `stats.troughQps.median/range` | `median=892.29 range=140.57` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 30 | stats.recoverySeconds 后端值=独立复算 | `stats.recoverySeconds` | `{'n': 3, 'median': 1.7, 'min': 1.3, 'max': 1.8, 'range': 0.5}` | verify-repeat-stats 口径 | {"metric": "recoverySeconds" "n": 3 "median": 1.7 "min": 1.3 "max": 1.8 "range": 0.5 "sampleStddev": 0.2646 "dispersionAssessed": true "note": null} | **PASS** |
| 31 | stats.recoverySeconds 中位数/极差上屏 | `stats.recoverySeconds.median/range` | `median=1.7 range=0.5` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 32 | stats.ddlWaitedClientMs 后端值=独立复算 | `stats.ddlWaitedClientMs` | `{'n': 3, 'median': 26086.0, 'min': 25589.0, 'max': 26188.0, 'range': 599.0}` | verify-repeat-stats 口径 | {"metric": "ddlWaitedClientMs" "n": 3 "median": 26086 "min": 25589 "max": 26188 "range": 599 "sampleStddev": 320.472 "dispersionAssessed": true "note": null} | **PASS** |
| 33 | stats.ddlWaitedClientMs 中位数/极差上屏 | `stats.ddlWaitedClientMs.median/range` | `median=26086 range=599` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 34 | stats.peakMdlPending 后端值=独立复算 | `stats.peakMdlPending` | `{'n': 3, 'median': 0.0, 'min': 0.0, 'max': 0.0, 'range': 0.0}` | verify-repeat-stats 口径 | {"metric": "peakMdlPending" "n": 3 "median": 0 "min": 0 "max": 0 "range": 0 "sampleStddev": 0 "dispersionAssessed": true "note": null} | **PASS** |
| 35 | stats.peakMdlPending 中位数/极差上屏 | `stats.peakMdlPending.median/range` | `median=0 range=0` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 36 | stats.peakLockWaits 后端值=独立复算 | `stats.peakLockWaits` | `{'n': 3, 'median': 0.0, 'min': 0.0, 'max': 0.0, 'range': 0.0}` | verify-repeat-stats 口径 | {"metric": "peakLockWaits" "n": 3 "median": 0 "min": 0 "max": 0 "range": 0 "sampleStddev": 0 "dispersionAssessed": true "note": null} | **PASS** |
| 37 | stats.peakLockWaits 中位数/极差上屏 | `stats.peakLockWaits.median/range` | `median=0 range=0` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 38 | stats.statementElapsedClientMs 后端值=独立复算 | `stats.statementElapsedClientMs` | `{'n': 3, 'median': 26086.0, 'min': 25589.0, 'max': 26188.0, 'range': 599.0}` | verify-repeat-stats 口径 | {"metric": "statementElapsedClientMs" "n": 3 "median": 26086 "min": 25589 "max": 26188 "range": 599 "sampleStddev": 320.472 "dispersionAssessed": true "note": null} | **PASS** |
| 39 | stats.statementElapsedClientMs 中位数/极差上屏 | `stats.statementElapsedClientMs.median/range` | `median=26086 range=599` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 40 | stats.wallDurationMs 后端值=独立复算 | `stats.wallDurationMs` | `{'n': 3, 'median': 57530.0, 'min': 56967.0, 'max': 61240.0, 'range': 4273.0}` | verify-repeat-stats 口径 | {"metric": "wallDurationMs" "n": 3 "median": 57530.0 "min": 56967 "max": 61240.0 "range": 4273 "sampleStddev": 2321.6229 "dispersionAssessed": true "note": null} | **PASS** |
| 41 | stats.wallDurationMs 中位数/极差上屏 | `stats.wallDurationMs.median/range` | `median=57530 range=4273` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0005\n批次测量窗口\n2026/12/18 21:39:13（+08:00 · Asia/Shanghai） → 2026/12/18 21:42:14（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 42 | QPS 跌幅 | `workloadImpact.dropPct` | `48.4` | #sec-impact + hero | 04 WORKLOAD IMPACT QPS 掉点、恢复曲线与 MDL 排队峰值 负载源 SYSBENCH · sysbench 1.0.17 负载镜像 / 脚本 severalnines/sysbench:latest orders_read_write 线程 / 时长 / 预热 8 线程 · 45 s · 预热 10 s · 间隔 1 s 目标表 / 规模 exp3.orders · 100000 行 · seed 42 DDL 偏移（相对负载起点） start 10.1 | **FAIL** |
| 43 | 基线 QPS | `workloadImpact.baselineQps` | `1656.6` | #sec-impact | 04 WORKLOAD IMPACT QPS 掉点、恢复曲线与 MDL 排队峰值 负载源 SYSBENCH · sysbench 1.0.17 负载镜像 / 脚本 severalnines/sysbench:latest orders_read_write 线程 / 时长 / 预热 8 线程 · 45 s · 预热 10 s · 间隔 1 s 目标表 / 规模 exp3.orders · 100000 行 · seed 42 DDL 偏移（相对负载起点） start 10.1 | **PASS** |
| 44 | 谷底 QPS | `workloadImpact.troughQps` | `855.43` | 曲线标注 | 谷底 855.43 · -48.4% \| 1.7 s 恢复 | **PASS** |
| 45 | 谷底标注逐字 | `troughQps 格式化` | `谷底 855.43` | SVG .chart-anno--accent | 谷底 855.43 · -48.4% \| 1.7 s 恢复 | **PASS** |
| 46 | 恢复秒数 | `workloadImpact.recoverySeconds` | `1.7` | #sec-impact | 04 WORKLOAD IMPACT QPS 掉点、恢复曲线与 MDL 排队峰值 负载源 SYSBENCH · sysbench 1.0.17 负载镜像 / 脚本 severalnines/sysbench:latest orders_read_write 线程 / 时长 / 预热 8 线程 · 45 s · 预热 10 s · 间隔 1 s 目标表 / 规模 exp3.orders · 100000 行 · seed 42 DDL 偏移（相对负载起点） start 10.1 | **PASS** |
| 47 | DDL 客户端等待 | `workloadImpact.ddlWaitedClientMs` | `26188` | 语句卡/指标 | 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复制 ALTER TABLE exp3.orders FORCE 执行事实 APPLIED 客户端耗时 26.19 s 锁等待超时上限 30 s errno 无 SQLSTATE 无 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1075 → 1082 算法细分 INPLACE_REBUILD 判决纪律（H3）：TABLE_ID 变化只能 | **PASS** |
| 48 | 指纹完整 | `workloadImpact.fingerprint.complete` | `True` | #sec-environment | 附录 / ENVIRONMENT & INTEGRITY 环境指纹、克隆校验与报告产物 性能数字必须与六要素环境指纹同屏（AGENTS 规则 2）；缺字段时显式列出，不得声称“实测完整”。 MySQL 版本 8.0.46 · MySQL Community Server - GPL innodb_buffer_pool_size 512.00 MB innodb_flush_method fsync innodb_io_capacity 200 磁盘类型 / 取证 docke | **PASS** |
| 49 | 并发度=8 | `fingerprint.concurrency` | `8` | #sec-environment + dgrid | 附录 / ENVIRONMENT & INTEGRITY 环境指纹、克隆校验与报告产物 性能数字必须与六要素环境指纹同屏（AGENTS 规则 2）；缺字段时显式列出，不得声称“实测完整”。 MySQL 版本 8.0.46 · MySQL Community Server - GPL innodb_buffer_pool_size 512.00 MB innodb_flush_method fsync innodb_io_capacity 200 磁盘类型 / 取证 docke | **PASS** |
| 50 | 算法 INPLACE_REBUILD | `statements[0].reconstruction.actualAlgorithm` | `INPLACE_REBUILD` | 05-algo-stage 算法药丸 | 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1075 → 1082 算法细分 INPLACE_REBUILD 判决纪律（H3）：TABLE_ID 变化只能表述为「表被重建了」；在缺少 stage 序列时，不得据此判定 COPY 或 INPLACE。算法结论只来自 stage 序列与下方探针返回的 errno、服务端 message。 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复 | **PASS** |
| 51 | 判决 AVAILABLE | `reconstruction.judgementStatus` | `AVAILABLE` | 算法块/语句卡 | 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1075 → 1082 算法细分 INPLACE_REBUILD 判决纪律（H3）：TABLE_ID 变化只能表述为「表被重建了」；在缺少 stage 序列时，不得据此判定 COPY 或 INPLACE。算法结论只来自 stage 序列与下方探针返回的 errno、服务端 message。 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复 | **PASS** |
| 52 | stage 条数 DOM=JSON | `reconstruction.stageEvents.length` | `22` | details.stage-seq .stage-seq__item | ui=22 | **PASS** |
| 53 | stage #01 | `stageEvents[0]` | `stage/sql/altering table` | .stage-seq__item[1] | stage/sql/altering table | **PASS** |
| 54 | stage #02 | `stageEvents[1]` | `stage/innodb/alter table (read PK and internal sort)` | .stage-seq__item[2] | stage/innodb/alter table (read PK and internal sort) | **PASS** |
| 55 | stage #03 | `stageEvents[2]` | `stage/innodb/alter table (read PK and internal sort)` | .stage-seq__item[3] | stage/innodb/alter table (read PK and internal sort) | **PASS** |
| 56 | stage #04 | `stageEvents[3]` | `stage/innodb/alter table (read PK and internal sort)` | .stage-seq__item[4] | stage/innodb/alter table (read PK and internal sort) | **PASS** |
| 57 | stage #05 | `stageEvents[4]` | `stage/innodb/alter table (read PK and internal sort)` | .stage-seq__item[5] | stage/innodb/alter table (read PK and internal sort) | **PASS** |
| 58 | stage #06 | `stageEvents[5]` | `stage/innodb/alter table (merge sort)` | .stage-seq__item[6] | stage/innodb/alter table (merge sort) | **PASS** |
| 59 | stage #07 | `stageEvents[6]` | `stage/innodb/alter table (merge sort)` | .stage-seq__item[7] | stage/innodb/alter table (merge sort) | **PASS** |
| 60 | stage #08 | `stageEvents[7]` | `stage/innodb/alter table (insert)` | .stage-seq__item[8] | stage/innodb/alter table (insert) | **PASS** |
| 61 | stage #09 | `stageEvents[8]` | `stage/innodb/alter table (insert)` | .stage-seq__item[9] | stage/innodb/alter table (insert) | **PASS** |
| 62 | stage #10 | `stageEvents[9]` | `stage/innodb/alter table (end)` | .stage-seq__item[10] | stage/innodb/alter table (end) | **PASS** |
| 63 | stage #11 | `stageEvents[10]` | `stage/innodb/alter table (read PK and internal sort)` | .stage-seq__item[11] | stage/innodb/alter table (read PK and internal sort) | **PASS** |
| 64 | stage #12 | `stageEvents[11]` | `stage/innodb/alter table (merge sort)` | .stage-seq__item[12] | stage/innodb/alter table (merge sort) | **PASS** |
| 65 | stage #13 | `stageEvents[12]` | `stage/innodb/alter table (insert)` | .stage-seq__item[13] | stage/innodb/alter table (insert) | **PASS** |
| 66 | stage #14 | `stageEvents[13]` | `stage/innodb/alter table (end)` | .stage-seq__item[14] | stage/innodb/alter table (end) | **PASS** |
| 67 | stage #15 | `stageEvents[14]` | `stage/innodb/alter table (end)` | .stage-seq__item[15] | stage/innodb/alter table (end) | **PASS** |
| 68 | stage #16 | `stageEvents[15]` | `stage/innodb/alter table (end)` | .stage-seq__item[16] | stage/innodb/alter table (end) | **PASS** |
| 69 | stage #17 | `stageEvents[16]` | `stage/innodb/alter table (end)` | .stage-seq__item[17] | stage/innodb/alter table (end) | **PASS** |
| 70 | stage #18 | `stageEvents[17]` | `stage/innodb/alter table (log apply table)` | .stage-seq__item[18] | stage/innodb/alter table (log apply table) | **PASS** |
| 71 | stage #19 | `stageEvents[18]` | `stage/sql/altering table` | .stage-seq__item[19] | stage/sql/altering table | **PASS** |
| 72 | stage #20 | `stageEvents[19]` | `stage/sql/committing alter table to storage engine` | .stage-seq__item[20] | stage/sql/committing alter table to storage engine | **PASS** |
| 73 | stage #21 | `stageEvents[20]` | `stage/innodb/alter table (end)` | .stage-seq__item[21] | stage/innodb/alter table (end) | **PASS** |
| 74 | stage #22 | `stageEvents[21]` | `stage/innodb/alter table (log apply table)` | .stage-seq__item[22] | stage/innodb/alter table (log apply table) | **PASS** |
| 75 | stage 逐条同序一致 | `reconstruction.stageEvents` | `22 条` | facts.stageSequence.items | ALL_22_MATCH | **PASS** |
| 76 | 视频要素 comparability | `shots/02-comparability.png` | `测量时刻（含时区）+ 批次父 runCode + 批次内可比声明` | 视频时间线 + .cmp-scope | shot_exists=True | **PASS** |
| 77 | 视频要素 qps_curve | `shots/03-impact-curve.png` | `QPS 掉点曲线 + 谷底/跌幅/恢复标注` | 视频时间线 + #sec-impact .chart-svg | shot_exists=True | **PASS** |
| 78 | 视频要素 inplace_rebuild | `shots/05-algo-stage.png` | `INPLACE_REBUILD 药丸与展开 stage 序列同框` | 视频时间线 + #sec-statements .statement | shot_exists=True | **PASS** |
| 79 | 视频要素 stage_evidence | `shots/07-stage-full.png` | `全部 stage 条目元素截图（条数绑 JSON）` | 视频时间线 + details.stage-seq .stage-seq__item | shot_exists=True | **PASS** |
| 80 | 视频要素 repeat_summary | `shots/10-repeat-stats.png` | `三次重复：原始观测 + 中位数/最小/最大/极差` | 视频时间线 + #sec-repeat .repeat__block | shot_exists=True | **PASS** |
| 81 | 成片总时长目标约 150s（135-185s 可接受，A+B 拼接） | `videos/vs13-final-purdat-repeat3-1440.webm` | `final=132.8s A=21.4s B=111.4s` | ffmpeg Duration 探测 | clipA=21.4 clipB=111.4 | **FAIL** |
| 82 | 入口粘贴 SQL 与提交体一致 | `POST /api/runs.sql` | `ALTER TABLE exp3.orders FORCE;` | #sql-input -> request 拦截 | "ALTER TABLE exp3.orders FORCE;" | **PASS** |
| 83 | 提交体 repeat=3 | `POST /api/runs.repeat` | `3` | #repeat-select + request 拦截 | ui=3 body=3 | **PASS** |
| 84 | 提交体 QPS_IMPACT 场景 | `scenario.type` | `QPS_IMPACT` | #workload-panel + request | {"type": "QPS_IMPACT" "targetSchema": "exp3" "targetTable": "orders" "workload": {"source": "SYSBENCH" "threads": 8 "durationS": 45 "warmupS": 10 "script": "orders_read_write" "reportIntervalS": 1 "seed": 42}} | **PASS** |
| 85 | 提交体目标表 exp3.orders | `scenario.targetSchema/targetTable` | `exp3/orders` | 解析表标签 + .wl-fixed | exp3.orders / script=orders_read_write · exp3.orders · interval=1s · seed=42 | **PASS** |
| 86 | 提交体负载 45/10/8 + 协议参数 | `scenario.workload` | `threads=8 durationS=45 warmupS=10 script=orders_read_write interval=1 seed=42` | #wl-duration/#wl-warmup/#wl-threads | {"source": "SYSBENCH" "threads": 8 "durationS": 45 "warmupS": 10 "script": "orders_read_write" "reportIntervalS": 1 "seed": 42} | **PASS** |
| 87 | POST 返回 2xx 且 runCode 跳转一致 | `POST /api/runs -> runCode` | `RH-20261218-0005` | response 状态 + 地址栏 /runs/<code> | status=200 urlCode=RH-20261218-0005 | **PASS** |
| 88 | 诚实等待态至少 2 个采样 | `（过程观测，非 run JSON）` | `samples=2` | .rp__server-stage/.rp__elapsed-clock | [{"phase": "early" "eyebrow": "LIVE RUN · RH-20261218-0005" "title": "正在准备一次性克隆实例…" "stage": "第 1/3 轮 · 起临时实例" "elapsed": "00:03" "elapsedNote": "（浏览器按 1 秒轮询观测，非服务端进度）" "honest": "页面只展示服务端真实返回的阶段与耗时；在阶段点落库前，不会把任何阶段标记为完成，也不提供百分比或预计剩余时间。"} {" | **PASS** |
| 89 | 等待态明示轮询口径（非伪造进度） | `RunProgress 文案常量` | `浏览器按 N 秒轮询观测，非服务端进度` | .rp__elapsed-note/.rp__honest | （浏览器按 1 秒轮询观测，非服务端进度） | **PASS** |
| 90 | 落盘 run 终态 SUCCEEDED | `status` | `SUCCEEDED` | 轮询 GET /api/runs/<code> |  | **PASS** |
| 91 | JSON repeatMeasurement.requestedRepeats=3 | `report.repeatMeasurement.requestedRepeats` | `3` | repeat 汇总节（B 段核对） | 3 | **PASS** |
| 92 | JSON 负载参数=提交体 | `report.workloadImpact.durationS/warmupS/threads` | `45/10/8` | #sec-environment + impact dgrid | 45/10/8 script=orders_read_write | **PASS** |
| 93 | 报告页 <title> 为朴数 Purdat | `static/report.html <title>` | `朴数 Purdat · 数据库变更预演报告` | document.title | 朴数 Purdat · 数据库变更预演报告 | **PASS** |
| 94 | 报告页头部品牌=朴数 Purdat | `AppHeader .brand` | `朴数 / Purdat` | .app-header .brand | 朴数 Purdat 变更预演 · 证据报告 | **PASS** |
| 95 | 报告页 kicker=PURDAT REPORT · code（无 REHEARSAL REPORT） | `ReportView hero-kicker` | `PURDAT REPORT · RH-20261218-0005` | .hero-kicker | PURDAT REPORT · RH-20261218-0005 SUCCEEDED | **PASS** |
| 96 | 报告页 footer 品牌=朴数 Purdat | `ReportView site-footer` | `朴数 Purdat` | .site-footer__brand | 朴数 Purdat | **PASS** |
| 97 | 报告页可见文本无独立旧品牌词 Rehearsal | `（DOM innerText 大小写敏感扫描）` | `0 处独立品牌词（小写连字符基础设施标识单列）` | document.body.innerText | [] | **PASS** |
| 98 | 报告页 rehearsal-* 小写 token 仅为基础设施标识 | `容器/卷真名（允许项）` | `全部匹配均为小写连字符标识符` | document.body.innerText | [] | **PASS** |
| 99 | 入口页头部品牌=朴数 Purdat | `AppHeader .brand` | `朴数 / Purdat` | / .app-header .brand | 朴数 Purdat 变更预演 · 证据报告 | **PASS** |
| 100 | 入口页可见文本无独立旧品牌词 Rehearsal | `（DOM innerText 大小写敏感扫描）` | `0 处独立品牌词` | document.body.innerText | [] | **PASS** |
| 101 | 入口页 rehearsal-* 小写 token 仅为基础设施标识（rehearsal-meta 为明确保留容器名） | `容器/卷真名（任务要求保留）` | `全部匹配均为小写连字符标识符` | document.body.innerText | ["rehearsal-meta"] | **PASS** |
| 102 | 目录导航无编号节点（.toc__index=0） | `VS-12 SectionNav 模板` | `0` | .toc .toc__index 元素数 | navIndexCount=0 | **PASS** |
| 103 | 目录导航无 01/ 数字前缀文案 | `VS-12 去编号` | `所有 .toc__link 文案` | .toc__link | [{"text": "批次结论" "label": "批次结论" "href": "#sec-conclusion"} {"text": "阶段轨道" "label": "阶段轨道" "href": "#sec-track"} {"text": "重复测量" "label": "重复测量" "href": "#sec-repeat"} {"text": "QPS 影响" "label": "QPS 影响" "href": "#sec-impact"} {"text": "语句 | **PASS** |
| 104 | 目录条目均为纯文字标签且锚点 #sec-* | `SectionNav items` | `批次结论/阶段轨道/[重复测量]/QPS 影响/语句与证据/环境指纹` | .toc__link | [{"text": "批次结论" "label": "批次结论" "href": "#sec-conclusion"} {"text": "阶段轨道" "label": "阶段轨道" "href": "#sec-track"} {"text": "重复测量" "label": "重复测量" "href": "#sec-repeat"} {"text": "QPS 影响" "label": "QPS 影响" "href": "#sec-impact"} {"text": "语句 | **PASS** |
| 105 | 缓存头 / → no-cache | `WebConfig HTML_CACHE_CONTROL` | `no-cache` | curl -D- 真实响应头（cache-headers.txt） | HTTP/1.1 200 / Cache-Control: no-cache / Last-Modified: Fri 18 Dec 2026 12:20:00 GMT / Content-Type: text/html | **PASS** |
| 106 | 缓存头 /index.html → no-cache | `WebConfig HTML_CACHE_CONTROL` | `no-cache` | curl -D- 真实响应头（cache-headers.txt） | HTTP/1.1 200 / Cache-Control: no-cache / Last-Modified: Fri 18 Dec 2026 12:20:00 GMT / Content-Type: text/html | **PASS** |
| 107 | 缓存头 /report.html → no-cache | `WebConfig HTML_CACHE_CONTROL` | `no-cache` | curl -D- 真实响应头（cache-headers.txt） | HTTP/1.1 200 / Cache-Control: no-cache / Last-Modified: Fri 18 Dec 2026 12:20:00 GMT / Content-Type: text/html | **PASS** |
| 108 | 缓存头 /runs/RH-20261218-0002 → no-cache | `WebConfig HTML_CACHE_CONTROL` | `no-cache` | curl -D- 真实响应头（cache-headers.txt） | HTTP/1.1 200 / Cache-Control: no-cache / Last-Modified: Fri 18 Dec 2026 12:20:00 GMT / Content-Type: text/html | **PASS** |
| 109 | 缓存头 main-yM925ue0.js → immutable 一年 | `WebConfig FINGERPRINTED_ASSET_CACHE_CONTROL` | `public, max-age=31536000, immutable` | curl -D- 真实响应头（cache-headers.txt） | HTTP/1.1 200 / Cache-Control: public max-age=31536000 immutable / Last-Modified: Fri 18 Dec 2026 12:20:00 GMT / Content-Type: text/javascript | **PASS** |
| 110 | 缓存头 main-BoAztBcK.css → immutable 一年 | `WebConfig FINGERPRINTED_ASSET_CACHE_CONTROL` | `public, max-age=31536000, immutable` | curl -D- 真实响应头（cache-headers.txt） | HTTP/1.1 200 / Cache-Control: public max-age=31536000 immutable / Last-Modified: Fri 18 Dec 2026 12:20:00 GMT / Content-Type: text/css | **PASS** |
| 111 | 缓存头不触碰 /api/** | `WebConfig Filter 路径分类` | `无 Cache-Control 头` | curl /api/runs/RH-20261218-0002 | HTTP/1.1 200 / Content-Type: application/json | **PASS** |
| 112 | no-cache 配合条件请求返回 304 | `Last-Modified 再验证` | `HTTP 304` | curl -H If-Modified-Since | ['Conditional GET / with If-Modified-Since -> HTTP 304 (expect 304)'] | **PASS** |
| 113 | 关键镜头截图齐全（入口/等待/报告/品牌） | `shots/*.png` | `12 张必需` | Playwright 截图 | missing=[] | **PASS** |
| 114 | A/B 片段与成片均落盘 | `videos/` | `clip-a + clip-b + final` | 文件系统 | final=True a=True b=True | **PASS** |

## A 段时间线（入口 → 提交 → 诚实等待）

| atSec | 镜头 | 说明 |
|---:|---|---|
| 6.82 | 00a-entry-paste | 粘贴解析 1 条/表 ['exp3.orders']；repeat=3；负载 45/10/8 |
| 9.66 | 00b-entry-config | 入口整页：品牌头 + 解析 + repeat + 负载面板 + 标题 |
| 12.72 | 00-submitted | POST 提交成功 status=200 runCode=RH-20261218-0005 |
| 16.51 | 00c-waiting-early | 等待早期 stage=第 1/3 轮 · 起临时实例 elapsed=00:03 |
| 21.91 | 00d-waiting-mid | 等待中段 stage=第 1/3 轮 · 顺序执行 1 条 elapsed=00:09 |

## B 段时间线（报告只读重放；下表 atSec 已加上 A 段偏移得到成片时间）

| 成片 atSec | B 段 atSec | 镜头 | 说明 |
|---:|---:|---|---|
| 25.9 | 4.51 | 01-hero | 报告 hero（父报告正文=R1 真实报告 + repeatMeasurement 汇总） |
| 30.2 | 8.8 | 02-comparability | 测量时刻含时区 + 批次父 runCode + 仅批次内可比声明 |
| 42.4 | 20.98 | 03-impact-curve | 曲线标注 ['谷底 855.43 · −48.4%', '1.7 s 恢复'] |
| 58.5 | 37.11 | 04-statement | 语句级结论 |
| 64.9 | 43.48 | 05-algo-stage | INPLACE_REBUILD 与展开序列同框；DOM stage 条数=22 |
| 76.7 | 55.34 | 06-stage-mid | stage 序列中段 |
| 85.4 | 64.0 | 07-stage-tail | stage 尾部 + 全条目元素截图 07-stage-full.png |
| 95.5 | 74.07 | 08-repeat-top | 批次身份条 + 可比性声明 + 计数 |
| 105.4 | 83.96 | 09-repeat-attempts | 三轮原始观测（含每轮测量时刻） |
| 115.2 | 93.82 | 10-repeat-stats | 汇总统计：中位数/最小/最大/极差/标准差 |
| 128.9 | 107.49 | 11-environment | 环境指纹六要素 + sql_mode |
| 134.9 | 113.5 | __end__ |  |

## 缓存头原始证据

```text
﻿VS-13 cache-header live assertions — 2026-12-18T21:20:25.8536608+08:00

===== GET / =====
HTTP/1.1 200
Cache-Control: no-cache
Last-Modified: Fri, 18 Dec 2026 12:20:00 GMT
Content-Type: text/html

===== GET /index.html =====
HTTP/1.1 200
Cache-Control: no-cache
Last-Modified: Fri, 18 Dec 2026 12:20:00 GMT
Content-Type: text/html

===== GET /report.html =====
HTTP/1.1 200
Cache-Control: no-cache
Last-Modified: Fri, 18 Dec 2026 12:20:00 GMT
Content-Type: text/html

===== GET /runs/RH-20261218-0002 =====
HTTP/1.1 200
Cache-Control: no-cache
Last-Modified: Fri, 18 Dec 2026 12:20:00 GMT
Content-Type: text/html

===== GET /report-assets/main-yM925ue0.js =====
HTTP/1.1 200
Cache-Control: public, max-age=31536000, immutable
Last-Modified: Fri, 18 Dec 2026 12:20:00 GMT
Content-Type: text/javascript

===== GET /report-assets/main-BoAztBcK.css =====
HTTP/1.1 200
Cache-Control: public, max-age=31536000, immutable
Last-Modified: Fri, 18 Dec 2026 12:20:00 GMT
Content-Type: text/css

===== GET /api/runs/RH-20261218-0002 =====
HTTP/1.1 200
Content-Type: application/json

===== GET /favicon.svg =====
HTTP/1.1 200
Last-Modified: Fri, 18 Dec 2026 11:11:27 GMT
Content-Type: image/svg+xml

Conditional GET / with If-Modified-Since -> HTTP 304 (expect 304)
```
