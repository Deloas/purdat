# VS-5 联调问题清单与证据索引

- 范围：入口页 Vue 化（替换 VS-1 原生粘贴页）、等待态诚实反馈、03 节日志块折叠、活后端真实链路联调。
- 基线：`207d3bf`（VS-4）；本目录证据由 `before.py` / `after.py` 用 Playwright（headless Chromium，1440×900 / 390×844，zh-CN）产出。
- 本轮是**功能联调，不做性能基准**，故不输出性能结论数字；日志/JSON 中出现的耗时仅为单次功能观测的原始字段。

## 1. 做了什么

1. **新入口页 `frontend/src/views/EntryView.vue`**：复用报告页同一套 token 与组件（AppHeader / Icon / StatusPill 等）。
   - 多语句 SQL 粘贴区，300 ms debounce 调 `POST /api/parse-preview`，显示真实切分语句数、作用表、全局 issues、「第 N 条与第 M 条对象相同」提示；竞态用 `previewSeq` 守卫。
   - 目标实例卡：`GET /api/target` 的版本、`sql_mode`、默认 schema、基线 hash、可达性胶囊与错误文案。
   - 克隆方式单选：跟随服务端默认（`cloneMethod=null`）/ 强制 `CLONE` / 强制 `LOGICAL`；高级参数 `<details>`（title / seed=42 / sqlMode / declaredHash）。
   - 提交校验：空 SQL、解析 0 语句、目标不可达时禁用提交并给内联反馈；成功后 `router.push('/runs/{runCode}')`。
   - 右侧栏：证据承诺 4 条 + `GET /api/runs` 最近运行（RouterLink 直达报告）。
2. **诚实等待组件 `frontend/src/components/RunProgress.vue`**，接入 `ReportView.vue` 的 1 s 轮询（复用既有 `GET /api/runs/{code}`，**未新增后端接口、未改 `/api/**` 契约**；`WebConfig.java` 仅注释更新）。
   - 六阶段 ladder：预检 → 起容器 → 克隆 → 校验 → 执行 → 汇总。阶段「完成」只由 `stageTrack` 已存在的 code + 真实 durationMs 驱动；活跃态由顶层 `status/currentStage` 映射。
   - 浏览器侧秒表（1 s）与「本状态已观察 mm:ss」，明确标注「浏览器按 1 秒轮询观测，非服务端进度」；**无百分比、无进度条、无剩余时间预测、无伪造完成态**；另附原始 stageTrack `<details>`。
   - 终态无报告时显示错误码/错误信息卡与「返回新建」；fixture 模式不轮询。
3. **03 节三个深色原始日志块收进 `<details class="log-collapse">`**（`runCommand` / `sysbenchRawLog` / `prepareLog`）：summary 显示名称、字段名、「N 行 · M 字符」与纯 CSS 箭头；展开后深色 `.evidence__body` 保持 `max-height:420px; overflow:auto` 内滚（design-system §10）。
4. 双入口 Vite 构建：`index.html`（入口）+ `report.html`（报告）共享 `main-*.js/css`；旧 VS-1 `app.js` / `styles.css` 与 VS-4 单入口 hash chunk 已从 `src/main/resources/static` 删除，产物已回灌。

## 2. 活后端真实链路（非 fixture 冒充）

- 环境：后端 `:18080`（`mvn -o spring-boot:run`，联调后已停止）；依赖容器 `slice-src:13306`（MySQL 8.0.46，schema `exp3`）、`rehearsal-meta:13307` 全程保留。
- 最终复跑 run：**`RH-20261218-0003`**（首轮 `RH-20261218-0002` 用于发现问题，JSON 未保留；后端日志在联调终端输出中）。
- 真实结果（见 `after/real-run.json`）：`status=SUCCEEDED`；批次 总 3 / 成 1 / 败 #2（errno 1060 `Duplicate column name 'channel'`）/ 跳 1，`halfApplied=true`，与预填的确定性示例预期一致；克隆实际路径 `CLONE`，`orders` 100000 行 COUNT/CHECKSUM 校验 match（后端日志）。
- Playwright 断言 **15/15 PASS**（`after/ui-result.json` 的 `checks`），桌面与移动 **console error / pageerror = 0**（`after/console-after.json` 为 `[]`；改前 `before/console-before.json` 同为 `[]`）。
- 等待态采样 9 次、秒表 `00:03 → 00:10` 真实走秒，全程 DOM 文本无百分比（`waiting_has_no_percent=true`）。
- 全程录像（含入口交互、提交、等待、报告、fixture 折叠验收）：[`videos/vs5-real-flow-1440.webm`](videos/vs5-real-flow-1440.webm)（2.7 MB）。

### 关键截图

| 时机 | 桌面 1440 | 移动 390 |
| --- | --- | --- |
| 改前原生页 | `before/screenshots/entry-1440-top.png`、`entry-1440-full.png` | `before/screenshots/entry-390-top.png` |
| 改后入口 | [`after/screenshots/entry-1440-top.png`](after/screenshots/entry-1440-top.png)、[`entry-1440-full.png`](after/screenshots/entry-1440-full.png)、[`entry-target-clone.png`](after/screenshots/entry-target-clone.png) | [`entry-390-top.png`](after/screenshots/entry-390-top.png) |
| 空 SQL 校验 | [`entry-validation-hint.png`](after/screenshots/entry-validation-hint.png)、[`entry-validation-empty.png`](after/screenshots/entry-validation-empty.png)（提交按钮禁用） | — |
| 诚实等待 | [`waiting-02.png`](after/screenshots/waiting-02.png)、[`waiting-05.png`](after/screenshots/waiting-05.png)、[`waiting-10.png`](after/screenshots/waiting-10.png)（后期真实阶段带耗时打勾） | [`waiting-390.png`](after/screenshots/waiting-390.png) |
| 真实报告 | [`report-hero.png`](after/screenshots/report-hero.png)、[`report-full.png`](after/screenshots/report-full.png)、[`report-sec03-real.png`](after/screenshots/report-sec03-real.png)（无负载空态） | [`report-390.png`](after/screenshots/report-390.png) |
| 03 节折叠（fixture 确定性验收） | [`fixture-logs-collapsed.png`](after/screenshots/fixture-logs-collapsed.png)、[`fixture-logs-rawlog-open.png`](after/screenshots/fixture-logs-rawlog-open.png)、[`fixture-logs-all-open.png`](after/screenshots/fixture-logs-all-open.png)、[`fixture-sec03-full.png`](after/screenshots/fixture-sec03-full.png) | — |

## 3. 03 节日志块前后深色面积对比

原始测量：`before/log-areas-before.json`、`after/log-areas-after.json`。

- **改前**：三块始终展开，深色 `.evidence` 面积合计 **980 360 px²**（1084 px 宽；178 640 + 509 260 + 292 460），截图 `before/screenshots/sec03-logs-flat.png`、`sec03-full.png`。
- **改后折叠态**：三个 `<details>` 盒高均为 **46 px**（summary 44 px + 边），只绘制 paper 色 summary 行，深色块不绘制；折叠时深色绘制面积 ≈ 0。
- **改后展开态**（几何实测）：`sysbenchRawLog` clientHeight **420** / scrollHeight **8339**、`prepareLog` **420 / 1199**，均为 `overflow-y: auto` 内滚；`runCommand` 内容仅 115 px 高，不出现滚动条。
- 测量注意：headless Chromium 对 closed `<details>` 的子树仍保留 `clientHeight/scrollHeight` 几何指标（脚本首版因此误判一次），折叠判定以 `<details>` 自身盒高 ≈ summary 高 + 截图为准，`after/log-areas-after.json` 保留了这两组数字与说明。

## 4. 联调发现并已修复的问题（1 个，数据诚实类）

- **硬编码 fixture 时间口径提示污染所有真实 run**：`ReportView.vue` 02 节原有一段写死的「`EXECUTE 82.74 s`（含 75 s sysbench：15 s 预热…）；语句 #1 `elapsedClientMs = 25 971 ms`」说明，数字来自快照 `RH-20261217-0020`。无 QPS 负载的真实 run（`RH-20261218-0002` 截图 `report-sec03-real.png` 首轮）也会显示，违反数据诚实原则。
- 修复：改为 `v-if="timeScope"`，仅当报告存在 `workloadImpact` 时渲染；`EXECUTE` 耗时取 `stageTrack[EXECUTE].durationMs`，负载时长/预热取 `workloadImpact.durationS/warmupS`，语句等待取 `statements[0].execution.elapsedClientMs`（回退 `workloadImpact.ddlWaitedClientMs`）。修复后真实 run 中该 callout 计数为 0（`real_timescope_hidden=true`）；fixture 下仍按真实字段渲染出 `82.74 s / 75 / 15 / 25,971 ms`（`fixture_timescope_bound=true`）。

## 5. 构建与测试

- `npm run build`（`vue-tsc -b && vite build`）零错误：产物 `static/report-assets/main-1dcw8__o.js`（183.62 kB）、`main-CYfzGHGt.css`（68.71 kB），`index.html` 与 `report.html` 均引用新 hash；已同步到 `target/classes/static` 供联调（联调后后端停止；`target/` 被 gitignore）。
- `mvn -o test`：**Tests run: 92, Failures: 0, Errors: 0, Skipped: 0 / BUILD SUCCESS**（13.853 s），完整输出见 `mvn-test.txt`。Java 侧仅注释改动，无测试需要新增。

## 6. 环境清理

- 联调产生的 `rh-run-rh-20261218-000x` 临时容器由后端 finally 全部删除（后端日志逐 run 打印「已清理临时容器」）。
- `docker ps -a` / `docker volume ls` / `docker network ls` 前后快照：`docker-ps-before.txt`、`docker-volumes-before.txt`、`docker-networks-before.txt`；对比无新增容器/卷/网络残留。
- 保留：`slice-src`、`rehearsal-meta`（按要求）；共享命名卷 `slice-clone-stage` 是 VS-2.1 起就存在的复用卷（before 卷清单中已在），未删除。

## 7. 遗留项（本轮未做，需后续决策）

1. **项目内文档描述过时（按额度本轮未改文档，仅记录）**：`rehearsal/README.md` L1 标题仍为「VS-1」；L5、L168 仍称「首页仍为零构建原生 HTML/JS，VS-1 的 `index.html + app.js + styles.css` 原样保留」；L188–189、L191 仍描述 `emptyOutDir:false` 与「`/` 仍是 VS-1 原生首页」。`docs/design-system.md` L315 目录树注释同样列着 `index.html app.js styles.css # VS-1 原生首页`（L321 关于 `WebConfig` forward 的描述仍正确）。
2. **等待 ladder 的克隆/校验粒度是近似映射**：`stageTrack` 的 `PHYSICAL_CLONE/LOGICAL_CLONE/DATADIR_PREPARE/VERIFY` 点在阶段整体返回后才落库，运行中拿不到细分实时点；因此 CLONE/VERIFY 步的活跃态由顶层 `status` + `currentStage`（如「起临时实例」）近似映射，服务端 `currentStage` 文案是准确事实来源。未为此新增轮询字段或后端接口。
3. `static/report-assets/` 仍保留多轮历史构建遗留的字体 hash 文件（内容寻址、体积小）；本轮只清理了被取代的两个旧 JS/CSS chunk 与 VS-1 三个文件，未做字体 GC。
4. 直接在浏览器访问 `/report.html` 会被 vue-router catch-all 重定向到 `/`；正常入口 `/` 与 `/runs/{runCode}`（含硬刷新，由 `WebConfig` forward 到 `report.html`）不受影响。
5. AppHeader 全站品牌副标在入口页仍显示「变更预演 · 证据报告」（作为两页连贯的品牌短句保留，组件内 `isEntry` 目前只用于隐藏入口页的「新建预演」按钮）；若产品要求入口页副标差异化，可直接按路由切换。
