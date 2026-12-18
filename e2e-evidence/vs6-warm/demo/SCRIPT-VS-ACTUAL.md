# §5.2 两分钟演示脚本 × 真实系统对照（VS-6，2026-12-18）

- 录制视频：[`videos/vs6-demo-real-flow-1440.webm`](videos/vs6-demo-real-flow-1440.webm)（1440×900，Playwright Chromium 无头录屏，8.64 MB）
- 录制脚本（可重复执行）：[`record_demo.py`](record_demo.py)；镜头时间轴 [`timeline.json`](timeline.json)；DOM/API 事实 [`facts.json`](facts.json)
- 本次真实 run：**RH-20261218-0013**（CLONE，SUCCEEDED，元数据库耗时 26.47 s，客户端录制墙钟 115.4 s ≈ 1:55）
- 原始响应：[`RH-20261218-0013.json`](RH-20261218-0013.json)；页面真实下载：[`RH-20261218-0013-report.md`](RH-20261218-0013-report.md)
- 关键帧：[`shots/`](shots/) 17 张 PNG（18 个镜头标记中的 `06-submitted` 只写入 `timeline.json`，不单独截图）；浏览器 console/pageerror：**0 条**（`facts.json.consoleErrors=[]`）
- 操作对象是真实 `http://localhost:18080/` + 一次性 Docker 克隆容器，**不是 fixture**。

## 0. 总结论

原 §5.2 分镜是按产品完整愿景（静态预判卡、120 万行 COPY 现场、QPS/MDL 实时滚动、scrubber、变更单弹窗）写的；当前 VS-6 代码里：

1. **能真实拍到且比旧稿更硬的证据**：两条 ALTER 的真实 run——#1 `INSTANT / rebuilt=NO / TABLE_ID 1071→1071 / 100 ms`，#2 `ALTER TABLE orders FORCE` 在 10 万行上真实重建：`INPLACE_REBUILD / rebuilt=YES / TABLE_ID 1071→1084 / 11716 ms`，带完整 `stage/innodb/alter table (...)` 序列与 ALGORITHM 探针阶梯（含 errno=1845 的 `Reason/Try` 解析，满足 H3/H4）。
2. **当前 Vue 入口不可达的镜头**：0:12 静态预判卡（入口只有浅解析）；0:42–1:30 的滚动重写行数、MDL 队列、QPS 曲线与 scrubber（QPS/MDL `scenario` 只能通过原始 `POST /api/runs` 请求体触发，`EntryView.vue` 无控件；本次普通提交 `workloadImpact=null`，报告 03 节显示真实空态）；1:46 的「变更单弹窗」（实际是复制/下载 Markdown，无模态）。
3. **数字对不上**：旧稿的 120 万行 / 179 MB / 28.7 s COPY / TABLE_ID 1607→1612 / 800 万行 672 s 均来自历史实验环境；当前演示库是固定的 10 万行 `orders`，克隆体积 `128315671 B`（含固定税），且 `FORCE` 在 MySQL 8.0.46 被判为 **INPLACE_REBUILD 而非 COPY**——这恰好演示了 H3 纪律：算法只能来自真实 stage/探针，不能按脚本预设写死。

## 1. 逐镜头对照（时间为视频内相对秒，来自 timeline.json）

| 原脚本 | 承诺内容 | 实际画面（镜头/时间） | 判定 | 处置 |
|---|---|---|---|---|
| 0:00 | 暗色页面，只有一行库状态 + 输入框，无 dashboard | `01-entry` 3.8s：暖纸风格 Vue 入口页，含标题/说明/SQL 输入/解析预览/目标卡/克隆方式/高级参数/最近运行；右侧目标卡 `REACHABLE · MySQL 8.0.46 · sql_mode · baseline hash` | 部分符合：信息在，但不是「一行 + 一个框」的极简布景 | 修订脚本描述为「单页工具，无图表 dashboard，首屏即输入」；暗色布景与现行设计系统（暖纸浅色）冲突，以现行视觉为准 |
| 0:06 | 粘贴两条 ALTER，浮出 `检测到 2 条变更，作用表 orders` | `02-paste-parse` 9.2s：粘贴 `ADD COLUMN channel ...` + `ALTER TABLE orders FORCE`；解析卡 `2 条语句`、作用表 `orders`，无 issue | **符合（文案略有差异）**：实际为「解析到 **2** 条变更语句」+ 表 tag `orders` | 修订脚本文案为实际 UI 文案 |
| 0:12 | 自动出两张静态预判卡：`INSTANT·无重建` / `COPY·需重建·体积未知`，带「预判/未实测」角标 | 无此组件。入口解析预览只给条数/类型/对象/静态问题；算法与重建判决只在 run 后报告中出现 | **不可达（功能未实现）** | 从两分钟主脚本删除该镜头；预判能力若做需新增前端组件 + 静态规则，属新功能，不在 VS-6 范围。修订版改为「提交后用真实判决替代预判」 |
| 0:18 | 点「全量克隆并真跑」，轨道显示 `起实例 27.6 s（预热 2.4 s）→ CLONE 120 万行/179 MB 1.2 s → 校验 0.97 s`，合计冷启 34.0 s/预热 8.8 s，模式 CLONE | `05-presubmit.png` 24.6s → timeline 标记 `06-submitted` 26.2s（无独立 PNG）：按钮实际文案「全量克隆并真跑」；克隆方式默认选中空值（跟随 `app.clone.method=CLONE`）。RH-0013 真实阶段：START_CONTAINER **4799** / PHYSICAL_CLONE **787** / DATADIR_PREPARE **385** / VERIFY **287** / EXECUTE **18021** / AGGREGATE **23** ms；克隆段合计 6258 ms，`actualMethod=CLONE`，体积 128315671 B | **数字/规模对不上，机制符合**：27.6/34.0/8.8 s 是旧百万行实验口径；本次 10 万行 CLONE 克隆段 6.3 s（含起实例），EXECUTE 因 FORCE 重建 11.7 s 占大头。预热收益的配对实测在 [../PAIRED-BENCHMARK.md](../PAIRED-BENCHMARK.md)（LOGICAL 冷启 37.7 s→warm 17.3 s 墙钟） | 修订脚本改用 RH-0013 当次真实数字或口播「以报告阶段条为准」；预热数字引用 VS-6 配对文档并标明口径 |
| 0:34 | 第一条结果：`0 ms 阻塞。没有重写。` + 四数字（4.1 s/否/binlog +0 B/并发 DML +1.2 MB），解释 4.1 s 是刷脏不是数据量 | `13-stmt1` 79.7s：#1 卡 `APPLIED`、客户端耗时 **100 ms**、`是否重建 否·未重建`、`TABLE_ID 1071→1071`、`算法细分 INSTANT`、探针阶梯全 supported；binlog 区块在卡片下方（本 run 无并发负载，`concurrentDmlBytes=null`，不显示 +1.2 MB） | **部分符合且更诚实**：「没有重写」有真实证据；但无「0 ms 阻塞」大标题与并发 DML 拆分（无负载场景）；耗时是 100 ms 不是 4.1 s | 修订为「100 ms，INSTANT，TABLE_ID 不变；无并发负载时并发 DML 为未采集，不编 +1.2 MB」 |
| 0:42 | 第二条运行中画面不静止：滚动已重写行数/剩余、MDL 队列、QPS 瞬时值；`COPY·重写 179 MB·进行中` | `07/08-running-*` 28.3/31.8s：只有阶段 ladder + 已用时钟 + 文案（如「顺序执行 2 条」），**无**行级进度推送、无 MDL/QPS 数字。FORCE 执行窗口约 11.7 s，视频中该段主要靠 ladder 活跃态与时钟 | **不可达（实时行进度/MDL/QPS 未接入入口提交）** | 主脚本删除「数字在动」要求；如实说明当前运行态是阶段粒度（ISSUES §7.2 已记录该近似映射）。负载场景证据保留在 VS-3 的 RH-20261217-0020 fixture 与 `e2e-evidence/run-j-*` |
| 1:08 | 第二条结果：`28.7 s。这张表被整个重写了。` 证据 `stage/sql/copy to tmp table · TABLE_ID 1607→1612` | `14-stmt2` 86.8s 与 `15-probes` 93.4s：#2 `APPLIED`、**11716 ms**、`rebuilt=YES`、`actualAlgorithm=INPLACE_REBUILD`、`TABLE_ID 1071→1084`；stage 为 `stage/innodb/alter table (read PK and internal sort) / (merge sort) / (insert) / (log apply table) ...`，**没有** `copy to tmp table`；探针 `instant.supported=false, errno=1845, message="...Try ALGORITHM=COPY/INPLACE."`，INPLACE/COPY 探针 supported=true | **结论方向符合（真实重写 + stage 证据），算法与数字对不上**：实测是 INPLACE_REBUILD 不是 COPY，耗时 11.7 s（10 万行），TABLE_ID 1071→1084。按 H3 不能改判成 COPY 去贴合旧脚本 | 修订脚本把这句改成「11.7 秒，表被重建了；stage 显示 INPLACE 排序/插入/log apply，所以是 INPLACE_REBUILD 而不是 COPY——算法是看见的不是猜的」。这是比旧稿更好的 H3/H4 演示点 |
| 1:12 | 同一克隆上跑反向 DDL（预先挂故意不提交事务），`BIGINT→INT` | 未拍摄：需要长事务 scenario + 第二条提交，当前入口无 scenario 控件；录制只提交一批两条 | **不可达（入口无负载/长事务编排）** | 从两分钟主脚本移除；该能力在后端 `longTransactionPrecheck`/`mdlScenario` 与 VS-2 证据中存在，需走原始 API 或后续加入口控件 |
| 1:18 | 红带出现，MDL 队列宽度 1→12，QPS 下落，字幕「第 3.2 秒，12 个查询在等 MDL」 | 无对应画面（`workloadImpact=null`，03 节为空态说明） | **不可达** | 同上；如需录该镜头，用 `POST /api/runs` 的 `scenario`（`mdlHoldS` 等）另录「负载场景版」，不混进当前入口演示 |
| 1:24 | `lock_wait_timeout(5s) 触发 · 变更失败` 判决 | 本批次两条均 APPLIED，无 1205/锁等待；`lockWaitTimeoutS=5` 作为配置在每张语句卡可见 | **本批次不适用** | 从主脚本移除；锁失败剧本需要 MDL scenario 配合 |
| 1:30 | 拖 scrubber 回 3.2 s，看长事务 trx_id/连接 id/已持有 42 s | `12-impact-empty` 74.7s：03 节「未采集 QPS/MDL 负载」真实空态（原因码 `WORKLOAD_IMPACT_ABSENT` 类），无图表无 scrubber | **不可达（本次 run 无负载序列）** | 主脚本改为停留 4 s 讲「无负载时不画假曲线、不补零」；scrubber 演示改用 `?fixture=1` 的 RH-20261217-0020（VS-5 已录过），或未来录 scenario 版 |
| 1:38 | 点「12」展开证据链：MDL 峰值 12 / performance_schema.metadata_locks / 100ms 采样 / 交叉验证 11 条 | 可拍的同源「可溯源」画面是 `15-probes`（探针 errno/message 原文）与 `16-environment` 98.3s（六要素指纹 + sql_mode + 克隆校验 + 报告指纹 sha256 + 复现命令） | 部分符合：溯源交互存在（折叠证据块、原始 SQL、errno message、指纹、Markdown），但 MDL 数字链本次无数据 | 修订脚本把「点 12」换成「展开探针阶梯与环境指纹」，口播同样落在『每个数字可溯源、缺失就标未采集』 |
| 1:46 | 点「生成变更单」弹出 Markdown（完整指纹 + `./rehearse --ddl ...`） | `17-markdown` 104.5s：点击「复制完整 Markdown 报告」→ 真实下载按钮导出 `RH-20261218-0013-report.md`（3677 B），无弹窗；Markdown 含批次结论、环境指纹表、克隆、长事务预检、逐条判决与 `rehearse --run RH-20261218-0013 --seed 42` | **部分符合：产物真实存在且更完整，交互形态不同（下载/复制而非模态），复现命令是 runCode 形式而非旧 CLI 参数** | 修订脚本动作改为「复制 / 下载 Markdown」；命令文案以报告实际输出为准 |
| 1:52 | 口播：800 万行同类变更测过 672 s，超过规模只给量级 | 视频无口播音轨（Playwright 录屏）；画面无该声明。历史实验数字不在本次证据目录，无法在本 run 屏幕上溯源 | 不适合作为屏幕镜头；可保留为现场口播，但需引用对应实验记录 | 修订版把该句移出分镜表，标注为「演讲者备注，引用前核对实验文档」；两分钟录屏不承载无法溯源的数字 |
| 1:56 | 收尾：「我不预测你的生产，我要么在你的规模上测，要么告诉你我测不了」 | `18-recent` 110.3s：返回 `/`，最近运行首条 `RH-20261218-0013 SUCCEEDED 总2·成2·败—·跳0 26.47 s` | 符合收尾节奏（诚实证据 + 真实历史列表），收尾语为口播层 | 保留为口播；画面停在最近运行列表 |

## 2. 时长核对

- 视频操作墙钟 **115.4 s**（timeline 首镜 3.8 s 起、末镜停留至 115.4 s；Playwright 视频封装时长以播放器显示为准，约 1:55–1:58），满足「两分钟」目标。
- 真实 run 从提交（26.2s）到 hero 出现（55.1s）约 **28.9 s**：其中 run 内 `EXECUTE=18021 ms`（含 FORCE 11.7 s 与探针开销）是主因，克隆段仅 6.3 s。脚本通过在运行镜头保留约 23 s 覆盖真实等待，没有剪接造假；若改用内置 3 条失败批次（无 FORCE），run 约 10–17 s（CLONE/warm LOGICAL，见配对文档），总片可压到 ~100 s。
- 旧稿 0:24→0:34 只给第一条结果留 10 s 预算，在当前真实 FORCE 批次下不够（第一条 ~100 ms 其实先完成，但报告页在整批终态后才渲染，运行页不流式挂语句卡——这是当前产品形态，录制未伪造中间结果）。

## 3. 本次顺带修复的一处真实 UI 漂移

录制第一版（RH-20261218-0012）时发现：`StageTrack.vue` 图例把「EXECUTE 执行窗口（含 **75 s** 负载）」写死，普通无负载 run（RH-0012/0013）也显示，与数据诚实规则冲突。已做最小修复：

- [`../../src/components/StageTrack.vue`](../../src/components/StageTrack.vue)：新增可选 `loadSeconds` prop，图例按真实 `workloadImpact.durationS` 渲染；无负载时显示「EXECUTE 执行窗口（顺序执行语句）」。
- [`../../src/views/ReportView.vue`](../../src/views/ReportView.vue)：传入 `:load-seconds="timeScope?.loadS ?? null"`。
- 已 `npm run build` 回灌；RH-0013 视频 `11-track` 镜头中实际文案为「EXECUTE 执行窗口（顺序执行语句）」，`facts.json` 可复核。

## 4. 可重复录制说明

```powershell
# 依赖：slice-src(13306)、rehearsal-meta(13307) 在运行；后端 :18080 已启动（新构建产物）
cd <repo-root>
python e2e-evidence\vs6-warm\demo\record_demo.py
```

脚本每次提交一个新的真实 run（runCode 递增），自动覆盖 `videos/`、`shots/`、`facts.json`、`timeline.json` 与 `<runCode>.json/.md`；失败时保留 `shots/99-error.png` 并以非零码退出。录制前确认 18080 服务的是最新 `static/`（重新 `npm run build` 后需重启 `mvn spring-boot:run`，因为运行中的 JVM 从 `target/classes/static` 提供资源）。

## 5. 对产品文档 §5.2 的修改

已在《数据库变更预演-产品定位与MVP边界.md》§5.2 末尾新增「§5.2.1 VS-6 可录制修订版（2026-12-18）」，原愿景分镜保留不删。逐条变更：

1. 新增可执行的修订分镜与本证据目录链接，明确「以当次真实 run 数字为准、历史数字必须标实验条件」的规则不变。
2. 0:00/0:06 文案改为现行浅色暖纸 Vue UI 的真实文案（2 条语句、作用表 orders、目标卡含版本/sql_mode/hash）。
3. **删除 0:12 静态预判卡镜头**（功能不存在），替换为「提交→真实判决」，并在文档中标注该功能未实现、不得在演示中用预制卡片冒充。
4. 0:18 数字改为引用 VS-6 配对实测：10 万行 CLONE 克隆段 ~6.3 s（起实例 4.8 / CLONE LOCAL 0.8 / 准备 0.4 / 校验 0.3）；LOGICAL 冷启 37.7 s→预热 17.3 s 墙钟；mysqld 就绪段 2.4–2.5 s 与上报 `startContainerMs` 5.4–5.7 s 的口径区别写明。
5. 0:34/1:08 改用 RH-20261218-0013 真实证据：#1 INSTANT 100 ms/TABLE_ID 不变；#2 FORCE 11716 ms/INPLACE_REBUILD/TABLE_ID 1071→1084/innodb stage 序列；明确不得为贴合旧稿把 INPLACE_REBUILD 口播成 COPY（H3）。
6. **移除 1:12–1:30 的 MDL/QPS/scrubber 现场镜头**（入口不可达），改为 03 节诚实空态镜头，并保留 scenario 版/fixture 版作为可选补充的说明；不删除原文对该愿景的描述，只标注当前实现边界。
7. 1:38 改为真实可点的探针阶梯 + 环境指纹 + 完整 sql_mode；1:46 改为「复制/下载 Markdown（无弹窗）」，复现命令以报告中的 `rehearse --run <code> --seed 42` 为准；1:52/1:56 标注为演讲者口播而非屏幕承诺。
8. 补充录制产物路径与复跑命令，使「两分钟演示」成为可重复执行的脚本而非一次性录像。
