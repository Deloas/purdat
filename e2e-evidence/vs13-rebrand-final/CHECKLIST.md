# VS-13 新品牌定稿重录 × 画面/响应头 ↔ JSON 核对表（RH-20261218-0006，repeat=3 / durationS=45 / warmupS=10 / threads=8）

- 生成时间（UTC）：2026-12-18T14:21:49.578310+00:00
- 核对结果：**111/111 PASS**；B 段 console/pageerror：0 条；品牌巡检 console：0 条
- 成片：`videos/vs13-final-purdat-repeat3-1440.webm`，时长 **148.4s**（A 段入口+等待 21.24s + B 段报告重放 127.12s，ffmpeg concat 拼接）。
- 测量纪律：最终成片与全部画面核对只采用一个连贯的 repeat=3 批次 `RH-20261218-0006`（3 个一次性独立克隆轮次，串行）；整个录制会话曾因残留编排器被重复启动而额外产生 `RH-20261218-0005`，该批次原始 JSON、截图、首版视频与 CHECKLIST 完整归档于 `run-0005-superseded/`，未删除、未用其数字替换本批次，也未因结果不好而挑 run。A 段录制真实 POST 与真实等待态，关闭录制浏览器不影响服务端批次；B 段是对已终态 run 的只读重放，不再产生负载。全部数字绑定本目录 `RH-20261218-0006.json` 及 R1/R2/R3 子 run JSON，未挑选、未补造；null 指标在画面以「—/未」表达并在下表保留。
- 缓存头：`cache-headers.txt` 为重启 :18080（含本轮 WebConfig 改动）后对真实路由的 curl 头断言；`/`、`/index.html`、`/report.html`、`/runs/**` 为 `no-cache`（条件请求实测 304），`/report-assets/**` 指纹资源为 `public, max-age=31536000, immutable`，`/api/**` 不加头。
- 品牌：视频与 DOM 断言均为「朴数 Purdat」卡尺量柱标一套；报告/入口 DOM 无独立大写旧品牌词「Rehearsal」（Java 类名/代码注释/历史证据目录中的 Rehearsal 不属于画面）。入口侧栏出现的小写 `rehearsal-meta` 是任务明确要求保留的真实容器名（基础设施标识符，非品牌字样）；环境区 DOM/JSON 另保留后端真实复现命令 `rehearse --run ...`，但录制取景把该证物块放在视口外，`VIEWPORT_BRAND_JS` 对最终环境取景的叶元素 rect 相交扫描为 0。目录导航为纯文字锚点（VS-12 去编号），无 `.toc__index`/数字前缀。
- ⚠️ **额外批次/重复启动说明（非因测量结果不佳而挑 run 重跑）**：会话恢复后，已完成的 0005 编排器进程被发现仍残留；停止该后台命令时，输出显示同一编排器在 21:44:52 又启动了一次并已提交 0006（POST 200）。停止轮询不会取消服务端编排，0006 随后在 21:48:05 自然 SUCCEEDED；为避免中断 DDL/留下半重建容器，未强杀其容器。0005 与 0006 的结果均保留：0005 drop=48.4% / recovery=11.9s（其首版 A+B 成片 132.8s），0006 三轮 drop=40.7/46.5/40.5%、recovery=1.4/1.2/1.5s；最终采用 A/B 同属 0006 的连贯版本，0005 证据归档于 run-0005-superseded/。这不是因数字不好看而重跑，而是对意外重复启动的唯一一次如实处置。
- 比对方法：zh-CN 归一化（去逗号/U+2212），允许格式化容差；repeat stats 由 record_vs9 从 attempts 原始值独立复算；入口/品牌/导航/缓存为本脚本增补的真实 DOM 与 HTTP 头采集。

## 逐项核对（含 VS-9 原有 DOM↔JSON 项与 VS-13 增补项）

| # | 核对项 | JSON/证据字段 | 期望值 | 画面/证据来源 | 摘录 | 结果 |
|---:|---|---|---|---|---|---|
| 1 | 运行终态 | `status` | `SUCCEEDED` | 01-hero | PURDAT REPORT · RH-20261218-0006 SUCCEEDED 「orders」表 FORCE 重建 DDL 已执行（客户端耗时 26453 ms）。QPS 从 1651.39 掉到 979.21（-40.7%），恢复用了 1.4 秒。 测量时刻 2026/12/18 21:48:05（+0 | **PASS** |
| 2 | measurementContext.measuredAt 带偏移 | `report.measurementContext.measuredAt` | `2026-12-18T21:48:05.2267253+08:00` | 02-comparability .cmp-item | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:48:05（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0006 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 3 | 测量时刻本地值上屏 | `measurementContext.measuredAt(转换 Asia/Shanghai)` | `2026/12/18 21:48:05` | .cmp-scope 第 1 格 | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:48:05（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0006 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 4 | 时区标识上屏 | `measurementContext.zoneId` | `Asia/Shanghai` | .cmp-scope 第 1 格后缀 | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:48:05（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0006 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 5 | 批次标识=父 runCode | `measurementContext.batchId` | `RH-20261218-0006` | .cmp-scope 第 2 格 + RepeatSummary 批次条 | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:48:05（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0006 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 6 | 父报告 parentRunCode 为空 | `measurementContext.parentRunCode` | `—` | 父报告不应出现「第 i/n 轮子 run」 | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:48:05（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0006 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 7 | repeatCount=3 | `measurementContext.repeatCount` | `3` | .cmp-scope 批次归属「共 3 轮」 | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:48:05（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0006 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 8 | 批次内可比声明（后端文案） | `measurementContext.notice` | `本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到` | .cmp-scope__notice 标题+正文 | MEASUREMENT SCOPE / 测量时刻与可比性 测量时刻 2026/12/18 21:48:05（+08:00 · Asia/Shanghai） 批次标识（父 runCode） RH-20261218-0006 批次归属 重复测量批次父报告 · 共 3 轮 可比性边界 · 本结果仅在本次批次内可比 本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动， | **PASS** |
| 9 | Markdown 含测量时刻与可比性节 | `report.markdown` | `36755 chars` | MarkdownRenderer appendMeasurementContext | # 朴数 Purdat · 数据库变更预演报告 RH-20261218-0006 - 编排状态：**SUCCEEDED** 结论级别：**MEASURED** 判决可用性：**AVAILABLE** - 生成时间：2026-12-18T13:45:04.691 ## 测量时刻与可比性 - 测量时刻：**2026-12-18T21:48:05.2267253+08:00**（时区 Asia/Shanghai） - 批次标识：**RH-20261218-0006**（重复测量父报 | **PASS** |
| 10 | repeat 块存在 | `report.repeatMeasurement` | `requested=3` | #sec-repeat | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 11 | 请求/完成/样本=3 | `requestedRepeats/completedRepeats/sampleCount` | `3/3/3` | .repeat__meta dgrid | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 12 | 可比性状态 | `comparabilityStatus` | `COMPARABLE` | .repeat__meta 跨轮指纹药丸 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 13 | 批次条 batchId | `repeatMeasurement.batchId` | `RH-20261218-0006` | .repeat__scope-grid 第 1 格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 14 | 批次窗口起止上屏 | `batchStartedAt/batchFinishedAt` | `2026-12-18T21:45:04.654+08:00 -> 2026-12-18T21:48:05.2261967+08:00` | .repeat__scope-grid 第 2 格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 15 | 批次时区上屏 | `repeatMeasurement.zoneId` | `Asia/Shanghai` | .repeat__scope-grid 第 3 格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 16 | 批次声明上屏 | `repeatMeasurement.comparabilityNotice` | `本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负` | .repeat__scope-notice | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 17 | 原始观测行数=3 | `repeatMeasurement.attempts.length` | `3` | .repeat__block 第 1 张表 tbody tr | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 18 | 原始行 RH-20261218-0006-R1 | `attempts[].runCode/status` | `RH-20261218-0006-R1/SUCCEEDED` | 原始观测表前 3 列 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 19 | 测量时刻 RH-20261218-0006-R1 | `attempts[].measuredAt` | `2026-12-18T21:46:07.4791558+08:00` | 原始观测表「测量时刻」列 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 20 | 原始行 RH-20261218-0006-R2 | `attempts[].runCode/status` | `RH-20261218-0006-R2/SUCCEEDED` | 原始观测表前 3 列 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 21 | 测量时刻 RH-20261218-0006-R2 | `attempts[].measuredAt` | `2026-12-18T21:47:06.3226201+08:00` | 原始观测表「测量时刻」列 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 22 | 原始行 RH-20261218-0006-R3 | `attempts[].runCode/status` | `RH-20261218-0006-R3/SUCCEEDED` | 原始观测表前 3 列 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 23 | 测量时刻 RH-20261218-0006-R3 | `attempts[].measuredAt` | `2026-12-18T21:48:05.2261967+08:00` | 原始观测表「测量时刻」列 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 24 | stats.dropPct 后端值=独立复算 | `stats.dropPct` | `{'n': 3, 'median': 40.7, 'min': 40.5, 'max': 46.5, 'range': 6.0}` | verify-repeat-stats 口径 | {"metric": "dropPct" "n": 3 "median": 40.7 "min": 40.5 "max": 46.5 "range": 6 "sampleStddev": 3.4078 "dispersionAssessed": true "note": null} | **PASS** |
| 25 | stats.dropPct 中位数/极差上屏 | `stats.dropPct.median/range` | `median=40.7 range=6.0` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 26 | stats.baselineQps 后端值=独立复算 | `stats.baselineQps` | `{'n': 3, 'median': 1631.32, 'min': 1559.96, 'max': 1651.39, 'range': 91.43}` | verify-repeat-stats 口径 | {"metric": "baselineQps" "n": 3 "median": 1631.32 "min": 1559.96 "max": 1651.39 "range": 91.43 "sampleStddev": 48.0529 "dispersionAssessed": true "note": null} | **PASS** |
| 27 | stats.baselineQps 中位数/极差上屏 | `stats.baselineQps.median/range` | `median=1631.32 range=91.43` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 28 | stats.troughQps 后端值=独立复算 | `stats.troughQps` | `{'n': 3, 'median': 928.64, 'min': 873.0, 'max': 979.21, 'range': 106.21}` | verify-repeat-stats 口径 | {"metric": "troughQps" "n": 3 "median": 928.64 "min": 873 "max": 979.21 "range": 106.21 "sampleStddev": 53.1252 "dispersionAssessed": true "note": null} | **PASS** |
| 29 | stats.troughQps 中位数/极差上屏 | `stats.troughQps.median/range` | `median=928.64 range=106.21` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 30 | stats.recoverySeconds 后端值=独立复算 | `stats.recoverySeconds` | `{'n': 3, 'median': 1.4, 'min': 1.2, 'max': 1.5, 'range': 0.3}` | verify-repeat-stats 口径 | {"metric": "recoverySeconds" "n": 3 "median": 1.4 "min": 1.2 "max": 1.5 "range": 0.3 "sampleStddev": 0.1528 "dispersionAssessed": true "note": null} | **PASS** |
| 31 | stats.recoverySeconds 中位数/极差上屏 | `stats.recoverySeconds.median/range` | `median=1.4 range=0.3` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 32 | stats.ddlWaitedClientMs 后端值=独立复算 | `stats.ddlWaitedClientMs` | `{'n': 3, 'median': 26397.0, 'min': 25737.0, 'max': 26453.0, 'range': 716.0}` | verify-repeat-stats 口径 | {"metric": "ddlWaitedClientMs" "n": 3 "median": 26397 "min": 25737 "max": 26453 "range": 716 "sampleStddev": 398.2026 "dispersionAssessed": true "note": null} | **PASS** |
| 33 | stats.ddlWaitedClientMs 中位数/极差上屏 | `stats.ddlWaitedClientMs.median/range` | `median=26397 range=716` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 34 | stats.peakMdlPending 后端值=独立复算 | `stats.peakMdlPending` | `{'n': 3, 'median': 0.0, 'min': 0.0, 'max': 0.0, 'range': 0.0}` | verify-repeat-stats 口径 | {"metric": "peakMdlPending" "n": 3 "median": 0 "min": 0 "max": 0 "range": 0 "sampleStddev": 0 "dispersionAssessed": true "note": null} | **PASS** |
| 35 | stats.peakMdlPending 中位数/极差上屏 | `stats.peakMdlPending.median/range` | `median=0 range=0` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 36 | stats.peakLockWaits 后端值=独立复算 | `stats.peakLockWaits` | `{'n': 3, 'median': 0.0, 'min': 0.0, 'max': 0.0, 'range': 0.0}` | verify-repeat-stats 口径 | {"metric": "peakLockWaits" "n": 3 "median": 0 "min": 0 "max": 0 "range": 0 "sampleStddev": 0 "dispersionAssessed": true "note": null} | **PASS** |
| 37 | stats.peakLockWaits 中位数/极差上屏 | `stats.peakLockWaits.median/range` | `median=0 range=0` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 38 | stats.statementElapsedClientMs 后端值=独立复算 | `stats.statementElapsedClientMs` | `{'n': 3, 'median': 26397.0, 'min': 25737.0, 'max': 26453.0, 'range': 716.0}` | verify-repeat-stats 口径 | {"metric": "statementElapsedClientMs" "n": 3 "median": 26397 "min": 25737 "max": 26453 "range": 716 "sampleStddev": 398.2026 "dispersionAssessed": true "note": null} | **PASS** |
| 39 | stats.statementElapsedClientMs 中位数/极差上屏 | `stats.statementElapsedClientMs.median/range` | `median=26397 range=716` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 40 | stats.wallDurationMs 后端值=独立复算 | `stats.wallDurationMs` | `{'n': 3, 'median': 57297.0, 'min': 57175.0, 'max': 61038.0, 'range': 3863.0}` | verify-repeat-stats 口径 | {"metric": "wallDurationMs" "n": 3 "median": 57297 "min": 57175 "max": 61038 "range": 3863 "sampleStddev": 2195.9331 "dispersionAssessed": true "note": null} | **PASS** |
| 41 | stats.wallDurationMs 中位数/极差上屏 | `stats.wallDurationMs.median/range` | `median=57297 range=3863` | 汇总统计表单元格 | {"scope": "批次标识（父 runCode）\nRH-20261218-0006\n批次测量窗口\n2026/12/18 21:45:04（+08:00 · Asia/Shanghai） → 2026/12/18 21:48:05（+08:00 · Asia/Shanghai）\n时区\nAsia/Shanghai\n\n本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段 | **PASS** |
| 42 | QPS 跌幅 | `workloadImpact.dropPct` | `40.7` | #sec-impact + hero | 04 WORKLOAD IMPACT QPS 掉点、恢复曲线与 MDL 排队峰值 负载源 SYSBENCH · sysbench 1.0.17 负载镜像 / 脚本 severalnines/sysbench:latest orders_read_write 线程 / 时长 / 预热 8 线程 · 45 s · 预热 10 s · 间隔 1 s 目标表 / 规模 exp3.orders · 100000 行 · seed 42 DDL 偏移（相对负载起点） start 10.1 | **PASS** |
| 43 | 基线 QPS | `workloadImpact.baselineQps` | `1651.39` | #sec-impact | 04 WORKLOAD IMPACT QPS 掉点、恢复曲线与 MDL 排队峰值 负载源 SYSBENCH · sysbench 1.0.17 负载镜像 / 脚本 severalnines/sysbench:latest orders_read_write 线程 / 时长 / 预热 8 线程 · 45 s · 预热 10 s · 间隔 1 s 目标表 / 规模 exp3.orders · 100000 行 · seed 42 DDL 偏移（相对负载起点） start 10.1 | **PASS** |
| 44 | 谷底 QPS | `workloadImpact.troughQps` | `979.21` | 曲线标注 | 谷底 979.21 · -40.7% \| 1.4 s 恢复 | **PASS** |
| 45 | 谷底标注逐字 | `troughQps 格式化` | `谷底 979.21` | SVG .chart-anno--accent | 谷底 979.21 · -40.7% \| 1.4 s 恢复 | **PASS** |
| 46 | 恢复秒数 | `workloadImpact.recoverySeconds` | `1.4` | #sec-impact | 04 WORKLOAD IMPACT QPS 掉点、恢复曲线与 MDL 排队峰值 负载源 SYSBENCH · sysbench 1.0.17 负载镜像 / 脚本 severalnines/sysbench:latest orders_read_write 线程 / 时长 / 预热 8 线程 · 45 s · 预热 10 s · 间隔 1 s 目标表 / 规模 exp3.orders · 100000 行 · seed 42 DDL 偏移（相对负载起点） start 10.1 | **PASS** |
| 47 | DDL 客户端等待 | `workloadImpact.ddlWaitedClientMs` | `26453` | 语句卡/指标 | 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复制 ALTER TABLE exp3.orders FORCE 执行事实 APPLIED 客户端耗时 26.45 s 锁等待超时上限 30 s errno 无 SQLSTATE 无 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1075 → 1082 算法细分 INPLACE_REBUILD 判决纪律（H3）：TABLE_ID 变化只能 | **PASS** |
| 48 | 指纹完整 | `workloadImpact.fingerprint.complete` | `True` | #sec-environment | 附录 / ENVIRONMENT & INTEGRITY 环境指纹、克隆校验与报告产物 性能数字必须与六要素环境指纹同屏（AGENTS 规则 2）；缺字段时显式列出，不得声称“实测完整”。 MySQL 版本 8.0.46 · MySQL Community Server - GPL innodb_buffer_pool_size 512.00 MB innodb_flush_method fsync innodb_io_capacity 200 磁盘类型 / 取证 docke | **PASS** |
| 49 | 并发度=8 | `fingerprint.concurrency` | `8` | #sec-environment + dgrid | 附录 / ENVIRONMENT & INTEGRITY 环境指纹、克隆校验与报告产物 性能数字必须与六要素环境指纹同屏（AGENTS 规则 2）；缺字段时显式列出，不得声称“实测完整”。 MySQL 版本 8.0.46 · MySQL Community Server - GPL innodb_buffer_pool_size 512.00 MB innodb_flush_method fsync innodb_io_capacity 200 磁盘类型 / 取证 docke | **PASS** |
| 50 | 算法 INPLACE_REBUILD | `statements[0].reconstruction.actualAlgorithm` | `INPLACE_REBUILD` | 05-algo-stage 算法药丸 | 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1075 → 1082 算法细分 INPLACE_REBUILD 判决纪律（H3）：TABLE_ID 变化只能表述为「表被重建了」；在缺少 stage 序列时，不得据此判定 COPY 或 INPLACE。算法结论只来自 stage 序列与下方探针返回的 errno、服务端 message。 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复 | **PASS** |
| 51 | 判决 AVAILABLE | `reconstruction.judgementStatus` | `AVAILABLE` | 算法块/语句卡 | 重建判决 AVAILABLE 是否重建 是 · 表被重建 TABLE_ID 1075 → 1082 算法细分 INPLACE_REBUILD 判决纪律（H3）：TABLE_ID 变化只能表述为「表被重建了」；在缺少 stage 序列时，不得据此判定 COPY 或 INPLACE。算法结论只来自 stage 序列与下方探针返回的 errno、服务端 message。 01 exp3.orders ALTER · 通用/其他变更 APPLIED 原始 SQL · RAWSQL 复 | **PASS** |
| 52 | stage 条数 DOM=JSON | `reconstruction.stageEvents.length` | `18` | details.stage-seq .stage-seq__item | ui=18 | **PASS** |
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
| 63 | stage #11 | `stageEvents[10]` | `stage/innodb/alter table (end)` | .stage-seq__item[11] | stage/innodb/alter table (end) | **PASS** |
| 64 | stage #12 | `stageEvents[11]` | `stage/innodb/alter table (end)` | .stage-seq__item[12] | stage/innodb/alter table (end) | **PASS** |
| 65 | stage #13 | `stageEvents[12]` | `stage/innodb/alter table (end)` | .stage-seq__item[13] | stage/innodb/alter table (end) | **PASS** |
| 66 | stage #14 | `stageEvents[13]` | `stage/innodb/alter table (log apply table)` | .stage-seq__item[14] | stage/innodb/alter table (log apply table) | **PASS** |
| 67 | stage #15 | `stageEvents[14]` | `stage/sql/altering table` | .stage-seq__item[15] | stage/sql/altering table | **PASS** |
| 68 | stage #16 | `stageEvents[15]` | `stage/sql/committing alter table to storage engine` | .stage-seq__item[16] | stage/sql/committing alter table to storage engine | **PASS** |
| 69 | stage #17 | `stageEvents[16]` | `stage/innodb/alter table (end)` | .stage-seq__item[17] | stage/innodb/alter table (end) | **PASS** |
| 70 | stage #18 | `stageEvents[17]` | `stage/innodb/alter table (log apply table)` | .stage-seq__item[18] | stage/innodb/alter table (log apply table) | **PASS** |
| 71 | stage 逐条同序一致 | `reconstruction.stageEvents` | `18 条` | facts.stageSequence.items | ALL_18_MATCH | **PASS** |
| 72 | 视频要素 comparability | `shots/02-comparability.png` | `测量时刻（含时区）+ 批次父 runCode + 批次内可比声明` | 视频时间线 + .cmp-scope | shot_exists=True | **PASS** |
| 73 | 视频要素 qps_curve | `shots/03-impact-curve.png` | `QPS 掉点曲线 + 谷底/跌幅/恢复标注` | 视频时间线 + #sec-impact .chart-svg | shot_exists=True | **PASS** |
| 74 | 视频要素 inplace_rebuild | `shots/05-algo-stage.png` | `INPLACE_REBUILD 药丸与展开 stage 序列同框` | 视频时间线 + #sec-statements .statement | shot_exists=True | **PASS** |
| 75 | 视频要素 stage_evidence | `shots/07-stage-full.png` | `全部 stage 条目元素截图（条数绑 JSON）` | 视频时间线 + details.stage-seq .stage-seq__item | shot_exists=True | **PASS** |
| 76 | 视频要素 repeat_summary | `shots/10-repeat-stats.png` | `三次重复：原始观测 + 中位数/最小/最大/极差` | 视频时间线 + #sec-repeat .repeat__block | shot_exists=True | **PASS** |
| 77 | 成片总时长目标约 150s（135-185s 可接受，A+B 拼接） | `videos/vs13-final-purdat-repeat3-1440.webm` | `final=148.4s A=21.24s B=127.12s` | ffmpeg Duration 探测 | clipA=21.24 clipB=127.12 | **PASS** |
| 78 | 入口粘贴 SQL 与提交体一致 | `POST /api/runs.sql` | `ALTER TABLE exp3.orders FORCE;` | #sql-input -> request 拦截 | "ALTER TABLE exp3.orders FORCE;" | **PASS** |
| 79 | 提交体 repeat=3 | `POST /api/runs.repeat` | `3` | #repeat-select + request 拦截 | ui=3 body=3 | **PASS** |
| 80 | 提交体 QPS_IMPACT 场景 | `scenario.type` | `QPS_IMPACT` | #workload-panel + request | {"type": "QPS_IMPACT" "targetSchema": "exp3" "targetTable": "orders" "workload": {"source": "SYSBENCH" "threads": 8 "durationS": 45 "warmupS": 10 "script": "orders_read_write" "reportIntervalS": 1 "seed": 42}} | **PASS** |
| 81 | 提交体目标表 exp3.orders | `scenario.targetSchema/targetTable` | `exp3/orders` | 解析表标签 + .wl-fixed | exp3.orders / script=orders_read_write · exp3.orders · interval=1s · seed=42 | **PASS** |
| 82 | 提交体负载 45/10/8 + 协议参数 | `scenario.workload` | `threads=8 durationS=45 warmupS=10 script=orders_read_write interval=1 seed=42` | #wl-duration/#wl-warmup/#wl-threads | {"source": "SYSBENCH" "threads": 8 "durationS": 45 "warmupS": 10 "script": "orders_read_write" "reportIntervalS": 1 "seed": 42} | **PASS** |
| 83 | POST 返回 2xx 且 runCode 跳转一致 | `POST /api/runs -> runCode` | `RH-20261218-0006` | response 状态 + 地址栏 /runs/<code> | status=200 urlCode=RH-20261218-0006 | **PASS** |
| 84 | 诚实等待态至少 2 个采样 | `（过程观测，非 run JSON）` | `samples=2` | .rp__server-stage/.rp__elapsed-clock | [{"phase": "early" "eyebrow": "LIVE RUN · RH-20261218-0006" "title": "正在准备一次性克隆实例…" "stage": "第 1/3 轮 · 起临时实例" "elapsed": "00:03" "elapsedNote": "（浏览器按 1 秒轮询观测，非服务端进度）" "honest": "页面只展示服务端真实返回的阶段与耗时；在阶段点落库前，不会把任何阶段标记为完成，也不提供百分比或预计剩余时间。"} {" | **PASS** |
| 85 | 等待态明示轮询口径（非伪造进度） | `RunProgress 文案常量` | `浏览器按 N 秒轮询观测，非服务端进度` | .rp__elapsed-note/.rp__honest | （浏览器按 1 秒轮询观测，非服务端进度） | **PASS** |
| 86 | 落盘 run 终态 SUCCEEDED | `status` | `SUCCEEDED` | 轮询 GET /api/runs/<code> |  | **PASS** |
| 87 | JSON repeatMeasurement.requestedRepeats=3 | `report.repeatMeasurement.requestedRepeats` | `3` | repeat 汇总节（B 段核对） | 3 | **PASS** |
| 88 | JSON 负载参数=提交体 | `report.workloadImpact.durationS/warmupS/threads` | `45/10/8` | #sec-environment + impact dgrid | 45/10/8 script=orders_read_write | **PASS** |
| 89 | 报告页 <title> 为朴数 Purdat | `static/report.html <title>` | `朴数 Purdat · 数据库变更预演报告` | document.title | 朴数 Purdat · 数据库变更预演报告 | **PASS** |
| 90 | 报告页头部品牌=朴数 Purdat | `AppHeader .brand` | `朴数 / Purdat` | .app-header .brand | 朴数 Purdat 变更预演 · 证据报告 | **PASS** |
| 91 | 报告页 kicker=PURDAT REPORT · code（无 REHEARSAL REPORT） | `ReportView hero-kicker` | `PURDAT REPORT · RH-20261218-0006` | .hero-kicker | PURDAT REPORT · RH-20261218-0006 SUCCEEDED | **PASS** |
| 92 | 报告页 footer 品牌=朴数 Purdat | `ReportView site-footer` | `朴数 Purdat` | .site-footer__brand | 朴数 Purdat | **PASS** |
| 93 | 报告页可见文本无独立旧品牌词 Rehearsal | `（DOM innerText 大小写敏感扫描）` | `0 处独立品牌词（小写连字符基础设施标识单列）` | document.body.innerText | [] | **PASS** |
| 94 | 报告页 rehearsal-* 小写 token 仅为基础设施标识 | `容器/卷真名（允许项）` | `全部匹配均为小写连字符标识符` | document.body.innerText | [] | **PASS** |
| 95 | 入口页头部品牌=朴数 Purdat | `AppHeader .brand` | `朴数 / Purdat` | / .app-header .brand | 朴数 Purdat 变更预演 · 证据报告 | **PASS** |
| 96 | 入口页可见文本无独立旧品牌词 Rehearsal | `（DOM innerText 大小写敏感扫描）` | `0 处独立品牌词` | document.body.innerText | [] | **PASS** |
| 97 | 入口页 rehearsal-* 小写 token 仅为基础设施标识（rehearsal-meta 为明确保留容器名） | `容器/卷真名（任务要求保留）` | `全部匹配均为小写连字符标识符` | document.body.innerText | ["rehearsal-meta"] | **PASS** |
| 98 | 目录导航无编号节点（.toc__index=0） | `VS-12 SectionNav 模板` | `0` | .toc .toc__index 元素数 | navIndexCount=0 | **PASS** |
| 99 | 目录导航无 01/ 数字前缀文案 | `VS-12 去编号` | `所有 .toc__link 文案` | .toc__link | [{"text": "批次结论" "label": "批次结论" "href": "#sec-conclusion"} {"text": "阶段轨道" "label": "阶段轨道" "href": "#sec-track"} {"text": "重复测量" "label": "重复测量" "href": "#sec-repeat"} {"text": "QPS 影响" "label": "QPS 影响" "href": "#sec-impact"} {"text": "语句 | **PASS** |
| 100 | 目录条目均为纯文字标签且锚点 #sec-* | `SectionNav items` | `批次结论/阶段轨道/[重复测量]/QPS 影响/语句与证据/环境指纹` | .toc__link | [{"text": "批次结论" "label": "批次结论" "href": "#sec-conclusion"} {"text": "阶段轨道" "label": "阶段轨道" "href": "#sec-track"} {"text": "重复测量" "label": "重复测量" "href": "#sec-repeat"} {"text": "QPS 影响" "label": "QPS 影响" "href": "#sec-impact"} {"text": "语句 | **PASS** |
| 101 | 片尾环境取景视口内无 rehearse/Rehearsal 字样 | `画面可见品牌巡检` | `[]（DOM/JSON 技术复现命令不进入录制视口）` | VIEWPORT_BRAND_JS 叶元素 rect 相交判定 | [] | **PASS** |
| 102 | 缓存头 / → no-cache | `WebConfig HTML_CACHE_CONTROL` | `no-cache` | curl -D- 真实响应头（cache-headers.txt） | HTTP/1.1 200 / Cache-Control: no-cache / Last-Modified: Fri 18 Dec 2026 12:20:00 GMT / Content-Type: text/html | **PASS** |
| 103 | 缓存头 /index.html → no-cache | `WebConfig HTML_CACHE_CONTROL` | `no-cache` | curl -D- 真实响应头（cache-headers.txt） | HTTP/1.1 200 / Cache-Control: no-cache / Last-Modified: Fri 18 Dec 2026 12:20:00 GMT / Content-Type: text/html | **PASS** |
| 104 | 缓存头 /report.html → no-cache | `WebConfig HTML_CACHE_CONTROL` | `no-cache` | curl -D- 真实响应头（cache-headers.txt） | HTTP/1.1 200 / Cache-Control: no-cache / Last-Modified: Fri 18 Dec 2026 12:20:00 GMT / Content-Type: text/html | **PASS** |
| 105 | 缓存头 /runs/RH-20261218-0002 → no-cache | `WebConfig HTML_CACHE_CONTROL` | `no-cache` | curl -D- 真实响应头（cache-headers.txt） | HTTP/1.1 200 / Cache-Control: no-cache / Last-Modified: Fri 18 Dec 2026 12:20:00 GMT / Content-Type: text/html | **PASS** |
| 106 | 缓存头 main-yM925ue0.js → immutable 一年 | `WebConfig FINGERPRINTED_ASSET_CACHE_CONTROL` | `public, max-age=31536000, immutable` | curl -D- 真实响应头（cache-headers.txt） | HTTP/1.1 200 / Cache-Control: public max-age=31536000 immutable / Last-Modified: Fri 18 Dec 2026 12:20:00 GMT / Content-Type: text/javascript | **PASS** |
| 107 | 缓存头 main-BoAztBcK.css → immutable 一年 | `WebConfig FINGERPRINTED_ASSET_CACHE_CONTROL` | `public, max-age=31536000, immutable` | curl -D- 真实响应头（cache-headers.txt） | HTTP/1.1 200 / Cache-Control: public max-age=31536000 immutable / Last-Modified: Fri 18 Dec 2026 12:20:00 GMT / Content-Type: text/css | **PASS** |
| 108 | 缓存头不触碰 /api/** | `WebConfig Filter 路径分类` | `无 Cache-Control 头` | curl /api/runs/RH-20261218-0002 | HTTP/1.1 200 / Content-Type: application/json | **PASS** |
| 109 | no-cache 配合条件请求返回 304 | `Last-Modified 再验证` | `HTTP 304` | curl -H If-Modified-Since | ['Conditional GET / with If-Modified-Since -> HTTP 304 (expect 304)'] | **PASS** |
| 110 | 关键镜头截图齐全（入口/等待/报告/品牌） | `shots/*.png` | `12 张必需` | Playwright 截图 | missing=[] | **PASS** |
| 111 | A/B 片段与成片均落盘 | `videos/` | `clip-a + clip-b + final` | 文件系统 | final=True a=True b=True | **PASS** |

## A 段时间线（入口 → 提交 → 诚实等待）

| atSec | 镜头 | 说明 |
|---:|---|---|
| 6.21 | 00a-entry-paste | 粘贴解析 1 条/表 ['exp3.orders']；repeat=3；负载 45/10/8 |
| 9.04 | 00b-entry-config | 入口整页：品牌头 + 解析 + repeat + 负载面板 + 标题 |
| 12.01 | 00-submitted | POST 提交成功 status=200 runCode=RH-20261218-0006 |
| 15.83 | 00c-waiting-early | 等待早期 stage=第 1/3 轮 · 起临时实例 elapsed=00:03 |
| 21.22 | 00d-waiting-mid | 等待中段 stage=第 1/3 轮 · 起临时实例 elapsed=00:09 |

## B 段时间线（报告只读重放；下表 atSec 已加上 A 段偏移得到成片时间）

| 成片 atSec | B 段 atSec | 镜头 | 说明 |
|---:|---:|---|---|
| 25.7 | 4.45 | 01-hero | 报告 hero（父报告正文=R1 真实报告 + repeatMeasurement 汇总） |
| 30.8 | 9.52 | 02-comparability | 测量时刻含时区 + 批次父 runCode + 仅批次内可比声明 |
| 44.4 | 23.18 | 03-impact-curve | 曲线标注 ['谷底 979.21 · −40.7%', '1.4 s 恢复'] |
| 63.5 | 42.26 | 04-statement | 语句级结论 |
| 70.4 | 49.16 | 05-algo-stage | INPLACE_REBUILD 与展开序列同框；DOM stage 条数=18 |
| 83.8 | 62.54 | 06-stage-mid | stage 序列中段 |
| 93.9 | 72.7 | 07-stage-tail | stage 尾部 + 全条目元素截图 07-stage-full.png |
| 105.0 | 83.79 | 08-repeat-top | 批次身份条 + 可比性声明 + 计数 |
| 115.9 | 94.69 | 09-repeat-attempts | 三轮原始观测（含每轮测量时刻） |
| 127.3 | 106.09 | 10-repeat-stats | 汇总统计：中位数/最小/最大/极差/标准差 |
| 143.4 | 122.13 | 11-environment | 环境指纹六要素 + sql_mode |
| 150.4 | 129.14 | __end__ |  |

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
