<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="frontend/public/brand/purdat-lockup-horizontal-reverse.png" />
    <img
      src="frontend/public/brand/purdat-lockup-horizontal.png"
      alt="朴数 Purdat 横排锁版：卡尺量柱标识 + 朴数 + Purdat —— 改库前先量一遍"
      width="360"
    />
  </picture>
</p>

# 朴数 Purdat · DB Rehearsal VS-6

数据库变更预演的可运行垂直切片：在一次性 MySQL 8.0 容器中克隆 10 万行 `orders`，按序真跑用户粘贴的 DDL，产出状态分离的报告 JSON/Markdown，并持久化到元数据库 6 张表。下文 §3 保留 VS-1 的 3 条确定性失败批次与冷启实测，VS-6 的默认 CLONE、warm LOGICAL 与两分钟演示入口见 §4、§5 及 `e2e-evidence/vs6-warm/`。

技术栈：Java 21 + Spring Boot 3.5.0 + Maven；`/` 提交页与 `/runs/{runCode}` 报告页均为 Vue 3 + TypeScript + Vite 双入口 MPA（构建产物已回灌 `static/` 并纳入 git，日常运行无需 npm；改动任一前端入口后需要 Node 20+ 重新构建，见 §5）。VS-6 为 LOGICAL 路径增加预热 datadir 模板；已在 Windows + Docker Desktop（WSL2）、JDK 21.0.10、Maven 3.9.14、`mysql:8.0.46` 上实测。

> **朴数 Purdat 是什么**：数据库 DDL 变更的「预演（rehearsal）」工具——在一次性 MySQL 8.0 容器里克隆真实量级数据，按序真跑你粘贴的 DDL，产出带环境指纹、Stage 证据序列、锁/重建判决、QPS 影响曲线与可逆性边界的 JSON/Markdown 报告。它不是 ER 建模工具，也不是变更审批平台。

## 三分钟跑起来

前置：Docker Desktop 已启动、JDK 21+（首次冷启需拉取 `mysql:8.0` 镜像并灌入 10 万行示例数据，耗时取决于网络）。

```powershell
git clone https://github.com/Deloas/purdat.git
cd purdat
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\start-demo.ps1
```

看到 `DB Rehearsal is ready.` 后打开 <http://localhost:18080/>，粘贴 `ALTER TABLE exp3.orders FORCE;` 提交即可；完整三步演示见 [QUICKSTART.md](QUICKSTART.md)。

> **演示口令说明**：仓库中出现的 `exp` / `meta` / `rh` / `rhbench` 等口令均为**本机一次性 Docker 容器的演示默认值**（见 `scripts/setup-*.ps1` 与 `src/main/resources/application.yml`，均可通过环境变量覆盖），只服务于本地一次性容器，不对应任何真实数据库或业务系统，请勿在真实环境复用。

## 与 Navicat Data Modeler / Bytebase 的定位差异

| 维度 | **Purdat 朴数（本仓库）** | Navicat Data Modeler | Bytebase |
| --- | --- | --- | --- |
| 解决的问题 | 这条 DDL 在同构 MySQL 实例上**真跑会发生什么**：锁等待、是否重建、耗时、QPS 掉点/恢复、首败后的半成品 | 数据库**模型设计与逆向**：ER 图、表结构、模型文档、结构同步 | 团队级数据库**变更管理**：工单、审批、发布流水线、审计与回滚 |
| 执行环境 | 每次预演新建并最终销毁的一次性 MySQL 8.0 容器 + 10 万行真实数据，可叠加 sysbench 负载 | 连接已有数据库做建模/同步，不提供隔离预演副本 | 在团队配置的目标实例/环境上执行已审批的变更 |
| 核心产物 | 不可变预演报告（JSON/MD）：H1–H4 判决、`TABLE_ID` 聚合、1845/1846 message 解析、stage 序列、`sql_mode`、环境指纹、影响曲线 | ER/模型文件、DDL 脚本、设计文档 | 工单、审批与发布记录、审计日志 |
| 使用形态 | 本地自托管的单用户演示/验证工具（Spring Boot + Vue 3），无外部依赖服务 | 商业桌面软件 | 商业平台，可自托管 |

一句话：**Navicat Data Modeler 管「模型长什么样」，Bytebase 管「变更由谁审批、发布到哪些库」，Purdat 管「发布之前，先在一次性副本里把变更真跑一遍并量出后果」。**

---

## 1. 起依赖：slice-src 源库与 rehearsal-meta 元数据库

需要本机可用的 Docker CLI 与 Docker Engine。

### 1.1 源库 slice-src（端口 13306，只读基准，程序不会对它执行变更 DDL）

在仓库根目录或本目录执行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\setup-source.ps1
```

脚本幂等：不存在则创建两个命名卷 `slice-src-data`（挂 `/var/lib/mysql`，datadir）与 `slice-clone-stage`（挂 `/clone-target`，VS-2.1 物理克隆共享落点），再 `docker run` 起名为 `slice-src` 的 `mysql:8.0` 容器（root 密码 `exp`，`innodb_buffer_pool_size=512MiB`），等待就绪后加载仓库 `experiments/exp3_setup.sql`、`exp3_fill.sql` 并调用 `CALL exp3.exp3_fill(100000)`。完成后 `exp3.orders` 为 100000 行。重复执行会 TRUNCATE 重灌；已存在但缺少 `/clone-target` 挂载的旧容器会被告警提示（CLONE 路径此时自动降级 LOGICAL，重建容器后获得直写能力）。

### 1.2 元数据库 rehearsal-meta（端口 13307，存 6 张表与报告快照）

```powershell
docker run -d --name rehearsal-meta -p 13307:3306 -e MYSQL_ROOT_PASSWORD=meta mysql:8.0
```

不需要手工建库建表：应用 JDBC URL 带 `createDatabaseIfNotExist=true`，首次启动自动创建 `rehearsal` 库，Flyway 自动执行 `src/main/resources/db/migration/V1__init.sql` 建好规格 §2 的 6 张表：`change_order`、`change_statement`、`baseline_snapshot`、`rehearsal_run`、`statement_run`、`metric_sample`。

> 每次预演另外创建名为 `rh-run-<runCode 小写>` 的一次性容器（宿主端口自动分配），run 结束（含失败）在 finally 中销毁。同一时刻只允许一个计时 run：编排层用 MySQL 命名锁 `GET_LOCK('db_rehearsal_bench', 0)` 串行化。

连接配置见 `src/main/resources/application.yml`（目标 `local-docker-80` → `localhost:13306/exp3`，元数据库 `localhost:13307/rehearsal`）。

---

## 2. 跑后端 / 前端 / 测试

```powershell
# 先 cd 到仓库根目录（含 pom.xml 的目录）

# 开发运行（依赖已缓存时用 -o 离线；新机器去掉 -o）
mvn -o spring-boot:run
```

启动后浏览器打开 <http://localhost:18080/> 。VS-5 起首页也是 Vue 提交入口，包含粘贴、解析预览、克隆方式与高级参数（seed / sql_mode / 声明基线 hash）、最近运行表；报告页路由为 `/runs/{runCode}`，支持直接访问与硬刷新（`WebConfig` forward 到 Vite 构建的 `report.html`，见 §5）。

也可以打 jar 运行：

```powershell
mvn -o -DskipTests package
java -jar target\db-rehearsal-0.1.0.jar
```

单元测试（当前 92 个纯 JUnit5 用例，覆盖 AC-7 切分 fixture、H1 聚合、1845/1846 message 解析、探测 SQL、重建判决、binlog 增量、指纹稳定性、克隆路径/命名规则、CLONE→LOGICAL 路由降级编排、VS-6 预热构造适配、长事务预检与 MDL 结论、QPS 影响分析（跌幅/恢复用时/谷底）与 sysbench 输出解析）：

```powershell
mvn -o test
```

主要 HTTP 接口：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/target` | 源目标连通性、版本、实例级 baselineHash、实际 sql_mode |
| POST | `/api/parse-preview` | body `{"sql":"..."}`，浅解析预览（条数/类型/对象/问题） |
| POST | `/api/runs` | 提交 ChangeSet，body `{"sql":"...","seed":42}`，返回 `{"runCode":"RH-..."}` |
| GET | `/api/runs` | 最近运行摘要 |
| GET | `/api/runs/{runCode}` | run 终态/轮询视图，内含完整不可变 `report`（§4 结构） |

无界面复现 AC-5（连续两次）的最小方式：把固定 SQL 写入 `req.json`（UTF-8 无 BOM），然后

```powershell
curl.exe -s -X POST http://localhost:18080/api/runs -H "Content-Type: application/json" --data-binary "@req.json"
# 轮询
curl.exe -s http://localhost:18080/api/runs/RH-20261217-0006
```

`req.json` 内容：

```json
{"sql":"ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';\nALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';\nCREATE TABLE slice_should_skip (id INT PRIMARY KEY);","seed":42}
```

---

## 3. 复现 AC-1（确定性失败批次；下文数字保留 VS-1 冷启历史口径）

### 3.1 操作

1. 确认 `slice-src`、`rehearsal-meta` 两个容器在运行，应用已在 18080 启动。
2. 打开 <http://localhost:18080/>。粘贴框已预填下面固定 3 条（也可手工粘贴）：

   ```sql
   ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';
   ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';
   CREATE TABLE slice_should_skip (id INT PRIMARY KEY);
   ```

3. 保持高级参数默认：目标 `local-docker-80`、`seed=42`、sql_mode 留空（自动抓取源实例会话值，脚本内任何 `SET sql_mode` 都会被忽略）。VS-1 历史批次固定使用「全量（逻辑克隆）」；当前默认克隆方式为 CLONE，要复现本节历史路径请在页面选择 LOGICAL。VS-6 起 LOGICAL 默认复用预热 datadir 模板（`WARM_DATADIR_ENABLED=true`），冷启复现需显式关闭该开关。
4. 点 **「全量克隆并真跑」**。VS-1 冷启记录约 40 秒；VS-6 同量级 10 万行数据的 warm LOGICAL 实测客户端墙钟约 17.3 秒（CLONE 约 10–11 秒），具体以当次报告的 stageTrack 为准。

### 3.2 预期结果（与仓库内样例一致）

- 阶段条依次出现 `起临时实例 → 逻辑克隆 100,000 行 → 校验（COUNT/CHECKSUM） → 顺序执行 3 条 → 生成报告`，每段真实毫秒，非 loading 动画。
- 顶部横幅逐字（无尾句号）：**第 2 条失败，前 1 条已生效；生产同序执行将留下半成品，DDL 隐式提交、无法整体回滚**。
- 批次区逐字：`总计 3 · 已生效 1 · 失败 #2 · 跳过 1`（`stopOnFailure=true` 保留在 JSON 中，首败即停，无开关）。
- 语句卡：
  - `#1 APPLIED`，`rebuilt=NO`、`actualAlgorithm=INSTANT`、`judgementStatus=AVAILABLE`，`TABLE_ID` 前后均为 `1068`，stage 仅 `stage/sql/altering table` 与 `stage/sql/committing alter table to storage engine`，binlog DDL 自身 237 字节（实测值，规格允许「0 附近以实测为准」）。
  - `#2 FAILED`，`errno=1060`、`SQLSTATE=42S21`、逐字 message `Duplicate column name 'channel'`，`rebuilt=UNKNOWN`、`judgementStatus=UNAVAILABLE`、原因码 `DDL_FAILED`（不得显示「未重建」）。
  - `#3 SKIPPED`，`rebuilt=UNKNOWN`、原因 `SKIPPED_NO_EVIDENCE`，`elapsed_client_ms=NULL`，`statement_run.evidence_json IS NULL`，无任何执行证据。
- 环境区：`MySQL 8.0.46`、实际 sql_mode、`seed=42`、`cloneMethod=LOGICAL`、克隆 100000 行、落地 `dataBytes=8929280` / `indexBytes=5816320`、`tableToPoolRatio=0.0274658203125`、指纹 sha256 非空；Markdown 可一键复制/下载，含批次结论与复现命令 `rehearse --run RH-... --seed 42`。
- 时间轴区域为 VS-2 空态：VS-1 不采集 MDL/QPS/锁等待，`metric_sample` 0 行，不展示模拟曲线。

### 3.3 本机一次真实运行的输出（run RH-20261217-0006）

墙钟 39.76 s（点击提交到轮询到终态），元数据库 `duration_ms=39417`。五段毫秒：

| 阶段 | 耗时 |
| --- | ---: |
| START_CONTAINER 起临时实例（含 mysqld 初始化，冷启） | 27266 ms |
| LOGICAL_CLONE 逻辑克隆 100000 行 | 6864 ms |
| VERIFY COUNT/CHECKSUM + ANALYZE | 174 ms |
| EXECUTE 顺序执行 3 条 | 4847 ms |
| AGGREGATE 生成报告 | 20 ms |

同一输入连续三次成功 run（0004/0005/0006）的报告指纹完全一致：

```text
68998f2940ce286ed8ec7845c6c56e9af315aeaca9a5cb5ece98a2a46b2f3095
```

（指纹输入为语句 hash 有序列表 + MySQL 版本 + sql_mode + seed + 克隆方式 + 对象级 baseline hash + buffer_pool + flush_method + io_capacity + change_buffering；换机器或换源库后值会变。）

完整输出样例：

- [`sample-report.json`](sample-report.json)：RH-20261217-0006 的 `report_json` 原文（即规格 §4 报告结构，9.2 KB）。
- [`sample-run-view.json`](sample-run-view.json)：`GET /api/runs/RH-20261217-0006` 的完整响应（含五段 `stageTrack` 与内嵌 report）。

AC-4 核验：`GET /api/runs/RH-20261217-0006` 二次拉取与首次终态响应一致；浏览器硬刷新 `/runs/RH-20261217-0006` 不 404 且渲染相同；元数据库当前 `change_order=6`、`change_statement=18`（每单 3 行）、`rehearsal_run=6`、`statement_run=12`（成功 run 每单 3 行）、`baseline_snapshot=4`（run 0003–0006）、`metric_sample=0`。其中 RH-20261217-0001/0002 是开发早期保留的编排级失败记录（无报告），不影响 AC-1～AC-7 的证据。

AC-5 核验：0004 与 0005 为同输入连续两次真实运行，#1/#2/#3 结果逐字段一致、指纹相同；每次 run 结束后 `docker ps -a --filter name=rh-run-` 均为空。

### 3.4 清理

```powershell
# 停止应用（Ctrl+C 或结束 mvn 进程）。一次性 rh-run-* 容器由程序 finally 自动销毁。
# 如需彻底关闭依赖：
docker stop slice-src rehearsal-meta
```

不要删除 `rehearsal-meta` 容器，除非你想让 Flyway 与全部运行历史从头初始化；`slice-src` 中的 `orders` 始终是 100000 行且不含 `channel` 列（所有 DDL 只打在一次性克隆容器上）。

---

## 4. VS-2/VS-2.1 补充：CLONE 物理克隆、MDL 场景与搬运税治理

- 克隆默认走物理路径（`app.clone.method=CLONE`）：在 `slice-src` 内 `CLONE LOCAL DATA DIRECTORY='/clone-target/rh-clone-<suffix>'`，数据直接写入共享命名卷 `slice-clone-stage`；一次性实例把同一卷挂到 `/var/lib/mysql` 并以卷内副本子目录作为 `--datadir`。CLONE 失败且 `app.clone.logical-fallback=true` 时自动降级 VS-1 逻辑克隆，请求/实际路径与降级原因写入报告 JSON/Markdown。
- VS-2.1 已移除旧的「docker cp 到 Windows 宿主 → 命名卷 → 递归 chown」中转。同机同请求配对实测（RH-20261217-0014 改造前 → RH-20261217-0015 改造后）：`datadirPrepareMs` 9588 → 343 ms（−96.4%），run 总耗时 17636 → 8698 ms（−50.7%），COUNT/CHECKSUM 一致；降级实测 RH-20261217-0016（`CLONE_STAGE_NOT_MOUNTED` → LOGICAL 成功）。完整指纹、口径与被否的远程 CLONE INSTANCE 方案见 [`e2e-evidence/clone-tax-comparison.md`](e2e-evidence/clone-tax-comparison.md)。
- VS-6 为 LOGICAL 路径增加可重复预热的干净 datadir 模板：`scripts/setup-warm-datadir.ps1` 创建/校验命名卷 `rh-warm-datadir`，run 时复制到一次性 `rh-run-data-*` 卷并启动，不再每次执行 `mysqld --initialize`。同请求配对实测（RH-20261218-0004 冷启 → RH-20261218-0007/0008 warm）：`startContainerMs` 25734 → 5442/5701 ms（约 −78%），客户端墙钟 37676 → 17465/17283 ms（约 −54%）；容器 `docker run` 到 MySQL 就绪段约 2.4s，卷复制与 marker 校验计入 `startContainerMs`。CLONE 仍走共享命名卷直写主路径，实测 RH-0005/RH-0009 同量级无回归；CLONE→warm LOGICAL 降级由 RH-0010（`CLONE_STAGE_NOT_MOUNTED`）验证。模板镜像 ID/口令哈希不匹配会自动重建，warm 准备失败会清理候选卷并回退冷启；完整指纹、风险与保护措施见 [`e2e-evidence/vs6-warm/PAIRED-BENCHMARK.md`](e2e-evidence/vs6-warm/PAIRED-BENCHMARK.md)。
- MDL/长事务实测场景与 VS-2 批次证据见 `e2e-evidence/run-a…run-i` 与 `e2e-evidence/app-log-excerpt.txt`。

---

## 5. Vue 双入口前端（VS-4 报告页，VS-5 入口页替换，VS-6 演示修正）

`/runs/{runCode}` 主报告页与 `/` 提交入口均已重建为 Vue 3 + TypeScript + Vite 双入口 MPA；VS-1 时期的原生 `index.html`、`app.js`、`styles.css` 已被 Vite 入口与 Vue 组件取代，不再保留在 `src/main/resources/static/`。图表全部为自绘内联 SVG（无图表库、无组件库），视觉与交互基线（色板/字体阶梯/间距/圆角阴影/动效曲线/诚实状态表达）见 [`docs/design-system.md`](docs/design-system.md)；可复用的项目级设计技能沉淀在工作区 `.trae/skills/rehearsal-frontend-design/SKILL.md`（位于 rehearsal git 仓库之外，供本工作区后续会话直接调用）。

当前入口边界：`frontend/index.html` 引导 `/` 的 `EntryView.vue`，`frontend/report.html` 引导 `/runs/{runCode}` 的 `ReportView.vue`；两个 HTML 共用 `src/main.ts` 与同一个 vue-router 实例。后端 `/api/**` 契约不变；`WebConfig` 仍把 `/runs/{runCode}` 的浏览器直达/硬刷新 forward 到 `/report.html`。

### 5.1 本地开发

```powershell
cd frontend
npm.cmd install        # 仅首次或 package.json 依赖变更时
npm.cmd run dev        # http://localhost:5173
```

- dev server 把 `/api` 代理到 `http://localhost:18080`；完整联调需另开终端在 `rehearsal/` 跑 `mvn -o spring-boot:run`。
- dev 下访问 <http://localhost:5173/> 打开 Vue 提交入口；访问 `/runs/RH-20261217-0020?fixture=1` 可强制使用 `public/fixtures/RH-20261217-0020-view.json`——取自 [`e2e-evidence/run-j-view.json`](e2e-evidence/run-j-view.json) 的真实 `GET /api/runs/RH-20261217-0020` 快照（含 VS-3 QPS/MDL 秒级证据），完全离线，不请求后端。Vite 中间件只把 `/runs/*` 重写到 `report.html`，`/` 保持入口页。
- 不带 `fixture` 时走真实接口 `GET /api/runs/{runCode}`；仅 dev 模式下网络错误或 5xx 才回退 fixture（404 不回退，避免把「run 不存在」伪装成数据）；生产构建不包含任何 fixture 自动回退逻辑。

### 5.2 构建与产物回灌

```powershell
npm.cmd run build      # 先 vue-tsc -b 类型检查，再 vite build
```

- 产物直接写入 `../src/main/resources/static/`：双入口 `index.html`、`report.html`，公共哈希资源目录 `report-assets/`（带内容 hash 的 JS/CSS/woff2 字体），以及 `fixtures/`（从 `frontend/public/fixtures/` 拷贝）。
- `vite.config.ts` 设置 `emptyOutDir: false`，构建不会清空 `static/` 下纳入版本管理的其他文件；它不会保留已经从源码入口移除的 VS-1 `app.js` / `styles.css`。多次构建后 `report-assets/` 里可能留下旧 hash 的 JS/CSS 与字体文件，确认两个 HTML/CSS 均无引用后可手工清理；提交前应保持目录只含当前引用资源与明确保留的兼容文件。
- Maven 未集成 node 插件：`static/` 下的构建产物已纳入 git，clone 后直接 `mvn -o spring-boot:run` 或 `mvn -o package` 即可访问 Vue 入口与报告页；只有修改了 `frontend/` 下源码或入口 HTML 才需要本机 Node 20+ 与 npm 重新执行上面的 build。
- 生产路由：`/` 直接由 `static/index.html` 引导 `EntryView.vue`；`/runs/{runCode}` 由 `WebConfig` forward 到 `/report.html`（History 路由，支持硬刷新与直接访问）。

### 5.3 前端验证基线（RH-20261217-0020 真实快照）

主报告页表达的核心叙事：阶段耗时轨道（按 `stageTrack` 真实段数动态渲染，RH-0020 为 6 段而非固定 5 段）、服务端/客户端 QPS 掉点与恢复曲线（可键盘操作的秒级 scrubber）、MDL 排队峰值（真实序列仅 `41030 ms` 一个非零点，峰值 8）、语句级结论与完整证据链、以及 `actualAlgorithm=UNKNOWN` / `judgementStatus=UNAVAILABLE` 时「判定不可用」的显式视觉表达（不猜测 COPY/INPLACE；`TABLE_ID` 变化仅表述为「表被重建」）。

已用 Playwright + Chromium 对构建前源码（Vite dev + fixture）完成核查：控制台无 error/4xx/5xx；三个图表 Tab 与 scrubber 键盘方向键可用；SectionNav 滚动高亮与点击锚点正确；复制按钮、`<details>` 折叠（含完整 `sql_mode`）正常；文本对比度达 WCAG AA；`prefers-reduced-motion: reduce` 下入场与曲线描绘动画全部直接就位；390 px 视口无页面级横向滚动（宽表格与 subnav 在各自滚动容器内横滑）。
