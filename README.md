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

# 朴数 Purdat · MySQL DDL 变更预演工作台

**粘贴一段 MySQL DDL，在一次性 MySQL 8 克隆容器里真跑一遍：锁等待、表重建判决、QPS 掉点与恢复、重复测量中位数，以及首败之后留下的半成品——全部产出带环境指纹、stage 证据序列与完整 `sql_mode` 的 JSON/Markdown 报告。**

> **状态**：单作者个人项目，可在本地 Docker 中端到端运行的原型；不是托管服务，也不是团队变更审批平台。
> 实测环境：MySQL **8.0.46**、JDK **21**、Spring Boot **3.5.0**、Vue 3 + TypeScript + Vite；最近一次演示批次 `RH-20261218-0006`（2026-12-18，3 轮重复测量，全部 SUCCEEDED / COMPARABLE）。
> 演示视频（约 2 分钟，1440p WebM，148 s）：[GitHub Release v1.0](https://github.com/Deloas/purdat/releases/tag/v1.0)

技术栈：Java 21 + Spring Boot 3.5.0 + Maven；`/` 提交页与 `/runs/{runCode}` 报告页均为 Vue 3 + TypeScript + Vite 双入口 MPA（构建产物已回灌 `src/main/resources/static/` 并纳入 git，clone 后直接 `mvn -o spring-boot:run` 即可，日常运行无需 Node；改动 `frontend/` 后才需要 Node 20+ 重新构建，见 §5）。已在 Windows + Docker Desktop（WSL2）、JDK 21.0.10、Maven 3.9.14、`mysql:8.0.46` 上实测。

<p align="center">
  <img src="docs/evidence/report-overview.png" alt="Purdat 报告页首屏：RH-20261218-0006 批次结论，QPS 跌幅 40.7%、1.4 秒恢复" width="920" />
</p>

**报告页首屏** —— 真实 run `RH-20261218-0006-R1`（测量时刻 2026-12-18 21:48:05 +08:00）。对 100,000 行的 `exp3.orders` 执行 `ALTER TABLE orders FORCE`，在 sysbench 8 线程混合读写负载下，服务端 QPS 从基线 **1,651.39** 掉到谷底 **979.21（−40.7%）**，DDL 客户端耗时 **26,453 ms**，结束后 **1.4 s** 恢复到基线 90% 以上；同一批次 3 轮跌幅中位数 **40.7%**（区间 40.5–46.5%，极差 6.0，样本标准差 3.4），恢复用时中位数 1.4 s（1.2–1.5 s）。**这些数字仅在本次批次内可比**：同一批次各轮共享 ChangeSet、seed=42、参数与环境指纹；跨批次、跨时段的运行受机器负载与环境漂移影响，不得直接比较或合并。

<p align="center">
  <img src="docs/evidence/impact-curve.png" alt="QPS 掉点与恢复曲线：DDL 窗口 26.5 秒，谷底 979.21 QPS（-40.7%），1.4 秒恢复" width="920" />
</p>

**QPS 影响曲线** —— 同一轮的服务端口径曲线（`SHOW GLOBAL STATUS` 差分 QPS/TPS，采样间隔 1 s；图中 DDL 窗口 26.5 s，谷底 979.21，1.4 s 恢复）。负载：sysbench 1.0.17 `orders_read_write`，8 线程 / duration 45 s / warmup 10 s / interval 1 s / seed 42。环境指纹：MySQL **8.0.46** Community GPL、`innodb_buffer_pool_size=512 MB`、`innodb_flush_method=fsync`、`innodb_io_capacity=200`、Docker Desktop WSL2 overlayfs（宿主 NVMe，磁盘未做裸盘标定）、并发度 **8**。服务端状态差分 QPS 与 sysbench 客户端 QPS 统计口径不同，页面明确标注、二者不可互换。

---

## 三分钟跑起来

前置：Docker Desktop 已启动、JDK 21+、Maven 3.9+（脚本会自检；首次冷启需拉取 `mysql:8.0` 镜像并灌入 10 万行示例数据，耗时取决于网络）。

```powershell
git clone https://github.com/Deloas/purdat.git
cd purdat
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\start-demo.ps1
```

看到 `DB Rehearsal is ready.` 后打开 <http://localhost:18080/>，粘贴 `ALTER TABLE exp3.orders FORCE;`，打开「负载测量」并保持重复测量 3 轮，提交即可；完整三步演示见 [QUICKSTART.md](QUICKSTART.md)。脚本幂等可重复运行，只使用本机一次性容器与命名卷，不连接任何真实业务库。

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

需要本机可用的 Docker CLI 与 Docker Engine。一键脚本 `scripts/start-demo.ps1` 会自动完成本节两件事；手工分步如下。

### 1.1 源库 slice-src（端口 13306，只读基准，程序不会对它执行变更 DDL）

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\setup-source.ps1
```

脚本幂等：不存在则创建两个命名卷 `slice-src-data`（挂 `/var/lib/mysql`，datadir）与 `slice-clone-stage`（挂 `/clone-target`，物理克隆共享落点），再 `docker run` 起名为 `slice-src` 的 `mysql:8.0` 容器（root 密码 `exp`，`innodb_buffer_pool_size=512MiB`），等待就绪后加载仓库内置的 `scripts/sql/exp3_setup.sql`、`scripts/sql/exp3_fill.sql` 并调用 `CALL exp3.exp3_fill(100000)`。完成后 `exp3.orders` 为 100000 行。重复执行会 TRUNCATE 重灌；已存在但缺少 `/clone-target` 挂载的旧容器会被告警提示（CLONE 路径此时自动降级 LOGICAL，重建容器后获得直写能力）。

> 仓内 `scripts/sql/` 已自带演示 schema 与灌数存储过程，clone 到任意机器均可独立完成初始化；脚本也兼容作者工作区中仓外的 `../experiments/exp3_*.sql` 布局作为回退。

### 1.2 元数据库 rehearsal-meta（端口 13307，存 5 张表与报告快照）

```powershell
docker run -d --name rehearsal-meta -p 13307:3306 -e MYSQL_ROOT_PASSWORD=meta mysql:8.0
```

不需要手工建库建表：应用 JDBC URL 带 `createDatabaseIfNotExist=true`，首次启动自动创建 `rehearsal` 库，Flyway 依次执行 `src/main/resources/db/migration/` 下的迁移：`V1__init.sql` 建立 `change_order`、`change_statement`、`baseline_snapshot`、`rehearsal_run`、`statement_run`、`metric_sample` 六张表；`V2__drop_metric_sample.sql` 删除从未接线、无任何读写方的死表 `metric_sample`（定性与「以后要加时序落库该怎么做」见 [决策记录](docs/decisions/2026-12-19-metric-sample-drop-and-orphan-reaper.md)），最终为 5 张表。报告曲线不依赖该表，实际时序是采样器内存点序列写入 `report_json.workloadImpact.series`。

> 每次预演另外创建名为 `rh-run-<runCode 小写>` 的一次性容器（宿主端口自动分配），正常 run 结束（含失败）在 finally 中销毁；**进程被强杀/断电等 finally 不执行的场景由 §1.3 的孤儿回收器兜底**。同一时刻只允许一个计时 run：编排层用 MySQL 命名锁 `GET_LOCK('db_rehearsal_bench', 0)` 串行化。

连接配置见 `src/main/resources/application.yml`（目标 `local-docker-80` → `localhost:13306/exp3`，元数据库 `localhost:13307/rehearsal`）。

### 1.3 硬崩溃残留回收（孤儿回收器，默认开启）

正常路径靠 finally 清理；但 JVM 被 `kill -9`、断电或 Docker Desktop 强退后，`rh-run-*` 容器、`rh-sb-*` sysbench 容器、`rhbench-*` 网络与 `rh-run-data-*` 一次性卷会残留。应用启动就绪后会异步扫一轮，之后**每 5 分钟**扫描一次（`OrphanReaper`）。

安全边界（误删防护）：

- 所有自建容器/网络/卷在创建时都打标签 `com.maz.rehearsal.owner=purdat`、`com.maz.rehearsal.run=<runCode>`、`com.maz.rehearsal.created_at=<ISO>`；回收**只认标签**，叠加「年龄 ≥ 30 分钟」且「归属 run 在本进程已不在运行」两个条件才删除；
- **绝不按 `rh-run-`/`rh-sb-`/`rhbench-` 名字前缀删除，也不跑全局 `docker prune`**；`slice-src`、`rehearsal-meta`、`rh-warm-datadir`、`slice-clone-stage` 等 fixture 资源不带我们的标签，永远不会被选中；
- 无标签、陌生 owner、缺 run、时间戳解析失败、年龄不足、run 仍在运行、存活判定异常——一律保留并打印 `KEEP` 理由；清单/inspect 失败按资源种类整体跳过（fail-closed）；
- 每个候选资源的 id、名字、年龄、运行态与判定理由，以及 `deleted/kept/deleteFailed/scanErrors` 汇总都会写进应用日志（`[orphan-reaper]` 前缀），可审计。

配置（`application.yml` 的 `app.reaper`，均可用环境变量覆盖）：

| 键 | 环境变量 | 默认 | 说明 |
| --- | --- | --- | --- |
| `enabled` | `ORPHAN_REAPER_ENABLED` | `true` | 关闭后启动扫描与周期扫描都不执行，也不探测 docker |
| `interval-ms` | `ORPHAN_REAPER_INTERVAL_MS` | `300000` | 周期扫描间隔（5 分钟，fixedDelay） |
| `stale-after-ms` | `ORPHAN_REAPER_STALE_AFTER_MS` | `1800000` | 资源年龄阈值（30 分钟） |
| `reap-volumes` | `ORPHAN_REAPER_REAP_VOLUMES` | `true` | 是否回收带标签的一次性卷 |

> 升级本机制**之前**产生的历史残留没有标签，回收器不会碰；确认无运行中的工作后按 [决策记录 §二.5](docs/decisions/2026-12-19-metric-sample-drop-and-orphan-reaper.md) 人工 inspect 后逐条清理，不要用全局 prune。

---

## 2. 跑后端 / 前端 / 测试

```powershell
# 先 cd 到仓库根目录（含 pom.xml 的目录）

# 开发运行（依赖已缓存时用 -o 离线；新机器去掉 -o）
mvn -o spring-boot:run
```

启动后浏览器打开 <http://localhost:18080/>。首页即 Vue 提交入口，包含粘贴、解析预览、克隆方式与高级参数（seed / sql_mode / 声明基线 hash）、最近运行表；报告页路由为 `/runs/{runCode}`，支持直接访问与硬刷新（`WebConfig` forward 到 Vite 构建的 `report.html`，见 §5）。

也可以打 jar 运行：

```powershell
mvn -o -DskipTests package
java -jar target\db-rehearsal-0.1.0.jar
```

单元测试（当前 **150 个**纯 JUnit 5 用例，`mvn -o test` 全绿：0 失败 / 0 错误 / 0 跳过；覆盖 AC-7 切分 fixture、H1 聚合、1845/1846 message 解析、探测 SQL、重建判决、binlog 增量、指纹稳定性、克隆路径/命名规则、CLONE→LOGICAL 路由降级编排、预热 datadir 构造适配、长事务预检与 MDL 结论、QPS 影响分析（跌幅/恢复用时/谷底）与 sysbench 输出解析，以及孤儿回收判定矩阵/编排/fail-closed、run 活性（含 repeat 子轮回溯）、docker inspect 解析与标签契约）：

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

无界面复现确定性失败批次（连续两次提交）的最小方式：把固定 SQL 写入 `req.json`（UTF-8 无 BOM），然后

```powershell
curl.exe -s -X POST http://localhost:18080/api/runs -H "Content-Type: application/json" --data-binary "@req.json"
# 用响应里的 runCode 轮询：
curl.exe -s http://localhost:18080/api/runs/<runCode>
```

`req.json` 内容：

```json
{"sql":"ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';\nALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';\nCREATE TABLE slice_should_skip (id INT PRIMARY KEY);","seed":42}
```

---

## 3. 确定性失败批次：一次真实冷启运行（RH-20261217-0006）

本节保留 2026-12-17 一次真实运行（run `RH-20261217-0006`）的操作路径与历史口径数字，用于对照「首败即停 + 半成品」的报告表达；在你自己的机器上重放时，runCode、自增 ID 与绝对耗时会不同，结论结构应一致。

### 3.1 操作

1. 确认 `slice-src`、`rehearsal-meta` 两个容器在运行，应用已在 18080 启动。
2. 打开 <http://localhost:18080/>。粘贴框已预填下面固定 3 条（也可手工粘贴）：

   ```sql
   ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';
   ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';
   CREATE TABLE slice_should_skip (id INT PRIMARY KEY);
   ```

3. 保持高级参数默认：目标 `local-docker-80`、`seed=42`、sql_mode 留空（自动抓取源实例会话值，脚本内任何 `SET sql_mode` 都会被忽略）。该历史批次固定使用「全量（逻辑克隆）」；当前默认克隆方式为 CLONE，要复现本节历史路径请在页面选择 LOGICAL。LOGICAL 路径默认复用预热 datadir 模板（`WARM_DATADIR_ENABLED=true`），需要冷启口径时显式关闭该开关。
4. 点 **「全量克隆并真跑」**。该次冷启记录约 40 秒；同量级 10 万行数据的 warm LOGICAL 实测客户端墙钟约 17.3 秒（CLONE 约 10–11 秒），具体以当次报告的 stageTrack 为准。

### 3.2 预期结果（与该次报告一致）

- 阶段条依次出现 `起临时实例 → 逻辑克隆 100,000 行 → 校验（COUNT/CHECKSUM） → 顺序执行 3 条 → 生成报告`，每段真实毫秒，非 loading 动画。
- 顶部横幅逐字（无尾句号）：**第 2 条失败，前 1 条已生效；生产同序执行将留下半成品，DDL 隐式提交、无法整体回滚**。
- 批次区逐字：`总计 3 · 已生效 1 · 失败 #2 · 跳过 1`（`stopOnFailure=true` 保留在 JSON 中，首败即停，无开关）。
- 语句卡：
  - `#1 APPLIED`，`rebuilt=NO`、`actualAlgorithm=INSTANT`、`judgementStatus=AVAILABLE`，`TABLE_ID` 前后均为 `1068`，stage 仅 `stage/sql/altering table` 与 `stage/sql/committing alter table to storage engine`，binlog DDL 自身 237 字节（实测值，规格允许「0 附近以实测为准」）。
  - `#2 FAILED`，`errno=1060`、`SQLSTATE=42S21`、逐字 message `Duplicate column name 'channel'`，`rebuilt=UNKNOWN`、`judgementStatus=UNAVAILABLE`、原因码 `DDL_FAILED`（不得显示「未重建」）。
  - `#3 SKIPPED`，`rebuilt=UNKNOWN`、原因 `SKIPPED_NO_EVIDENCE`，`elapsed_client_ms=NULL`，`statement_run.evidence_json IS NULL`，无任何执行证据。
- 环境区：`MySQL 8.0.46`、实际 sql_mode、`seed=42`、`cloneMethod=LOGICAL`、克隆 100000 行、落地 `dataBytes=8929280` / `indexBytes=5816320`、`tableToPoolRatio=0.0274658203125`、指纹 sha256 非空；Markdown 可一键复制/下载，含批次结论与复现命令 `rehearse --run RH-... --seed 42`。
- 该批次不采集 MDL/QPS/锁等待（早期无负载测量的运行），时间轴为空态，不展示模拟曲线；当时 `metric_sample` 表存在但为 0 行——该死表已由 V2 migration 删除（见 [决策记录](docs/decisions/2026-12-19-metric-sample-drop-and-orphan-reaper.md)），现行曲线数据在 `workloadImpact.series`。

### 3.3 该次真实运行的输出（RH-20261217-0006）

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

公开仓库不携带该 run 的 JSON 快照文件；你可以用 §2 的 curl 步骤在本地一次性容器中重新生成同结构报告，或直接参考仓库内保留的另一次真实运行快照 `frontend/public/fixtures/RH-20261217-0020-view.json`（见 §5.1；注意它是 RH-20261217-0020，与本节 RH-20261217-0006 不是同一次运行，数字不可混用）。

AC-4 核验：`GET /api/runs/RH-20261217-0006` 二次拉取与首次终态响应一致；浏览器硬刷新 `/runs/RH-20261217-0006` 不 404 且渲染相同。作者本机当时元数据库为 `change_order=6`、`change_statement=18`（每单 3 行）、`rehearsal_run=6`、`statement_run=12`（成功 run 每单 3 行）、`baseline_snapshot=4`（run 0003–0006）、`metric_sample=0`（V1 时代的历史观察；该表后由 V2 删除，全新库不再有此表）；全新 clone 的元数据库自增编号会不同，以实际为准。其中 RH-20261217-0001/0002 是开发早期保留的编排级失败记录（无报告），不影响 AC-1～AC-7 的证据。

AC-5 核验：0004 与 0005 为同输入连续两次真实运行，#1/#2/#3 结果逐字段一致、指纹相同；每次 run 结束后 `docker ps -a --filter name=rh-run-` 均为空。

### 3.4 清理

```powershell
# 停止应用（Ctrl+C 或结束 mvn 进程）。正常退出时一次性 rh-run-* / rh-sb-* 容器、
# rhbench-* 网络与 rh-run-data-* 卷由程序 finally 销毁；
# 若进程被强杀/断电导致 finally 未执行，重启应用后由孤儿回收器按标签+年龄+run 活性回收（见 §1.3）。
# 如需彻底关闭依赖：
docker stop slice-src rehearsal-meta
```

不要删除 `rehearsal-meta` 容器，除非你想让 Flyway 与全部运行历史从头初始化；`slice-src` 中的 `orders` 始终是 100000 行且不含 `channel` 列（所有 DDL 只打在一次性克隆容器上）。回收器不会触碰 `slice-src`、`rehearsal-meta`、`rh-warm-datadir`、`slice-clone-stage` 这些无标签 fixture 资源。

---

## 4. 物理克隆、MDL 场景与克隆搬运税治理

- 克隆默认走物理路径（`app.clone.method=CLONE`）：在 `slice-src` 内执行 `CLONE LOCAL DATA DIRECTORY='/clone-target/rh-clone-<suffix>'`，数据直接写入共享命名卷 `slice-clone-stage`；一次性实例把同一卷挂到 `/var/lib/mysql` 并以卷内副本子目录作为 `--datadir`。CLONE 失败且 `app.clone.logical-fallback=true` 时自动降级为 LOGICAL 逻辑克隆，请求/实际路径与降级原因写入报告 JSON/Markdown。
- 共享命名卷直写已移除旧的「`docker cp` 到 Windows 宿主 → 命名卷 → 递归 chown」中转。同机同请求配对实测（RH-20261217-0014 改造前 → RH-20261217-0015 改造后）：`datadirPrepareMs` 9588 → 343 ms（−96.4%），run 总耗时 17636 → 8698 ms（−50.7%），COUNT/CHECKSUM 一致；降级路径由 RH-20261217-0016（`CLONE_STAGE_NOT_MOUNTED` → LOGICAL 成功）验证。完整指纹、口径与被否的远程 `CLONE INSTANCE` 方案见 [`docs/benchmarks/clone-tax-comparison.md`](docs/benchmarks/clone-tax-comparison.md)。
- LOGICAL 路径支持可重复预热的干净 datadir 模板：`scripts/setup-warm-datadir.ps1` 创建/校验命名卷 `rh-warm-datadir`，run 时复制到一次性 `rh-run-data-*` 卷并启动，不再每次执行 `mysqld --initialize`。同请求配对实测（RH-20261218-0004 冷启 → RH-20261218-0007/0008 warm）：`startContainerMs` 25734 → 5442/5701 ms（约 −78%），客户端墙钟 37676 → 17465/17283 ms（约 −54%）；CLONE 仍走共享命名卷直写主路径，RH-0005/RH-0009 同量级无回归；CLONE→warm LOGICAL 降级由 RH-0010（`CLONE_STAGE_NOT_MOUNTED`）验证。模板镜像 ID/口令哈希不匹配会自动重建，warm 准备失败会清理候选卷并回退冷启；完整指纹、风险与保护措施见 [`docs/benchmarks/warm-datadir-paired-benchmark.md`](docs/benchmarks/warm-datadir-paired-benchmark.md)。
- MDL/长事务实测场景（`MDL_LOCK_WAIT`）由编排器在一次性实例内构造，场景实现见 [`MdlLockScenario.java`](src/main/java/com/maz/rehearsal/lock/MdlLockScenario.java)，判决口径与单测见 [`MdlConclusionTest.java`](src/test/java/com/maz/rehearsal/lock/MdlConclusionTest.java)。原始抓证日志属于内部工作产物、不随公开仓库分发，可按上述基准文档的复现步骤在本地一次性容器中重测。

---

## 5. Vue 双入口前端（报告页 + 提交入口）

`/runs/{runCode}` 主报告页与 `/` 提交入口均为 Vue 3 + TypeScript + Vite 双入口 MPA；早期原生 `index.html`、`app.js`、`styles.css` 已被 Vite 入口与 Vue 组件取代，不再保留在 `src/main/resources/static/`。图表全部为自绘内联 SVG（无图表库、无组件库），视觉与交互基线（色板/字体阶梯/间距/圆角阴影/动效曲线/诚实状态表达）见 [`docs/design-system.md`](docs/design-system.md)。

当前入口边界：`frontend/index.html` 引导 `/` 的 `EntryView.vue`，`frontend/report.html` 引导 `/runs/{runCode}` 的 `ReportView.vue`；两个 HTML 共用 `src/main.ts` 与同一个 vue-router 实例。后端 `/api/**` 契约不变；`WebConfig` 仍把 `/runs/{runCode}` 的浏览器直达/硬刷新 forward 到 `/report.html`。

### 5.1 本地开发

```powershell
cd frontend
npm.cmd install        # 仅首次或 package.json 依赖变更时
npm.cmd run dev        # http://localhost:5173
```

- dev server 把 `/api` 代理到 `http://localhost:18080`；完整联调需另开终端在 `rehearsal/` 跑 `mvn -o spring-boot:run`。
- dev 下访问 <http://localhost:5173/> 打开 Vue 提交入口；访问 `/runs/RH-20261217-0020?fixture=1` 可强制使用 retained fixture `frontend/public/fixtures/RH-20261217-0020-view.json`——一份真实 `GET /api/runs/RH-20261217-0020` 响应快照（含 QPS/MDL 秒级证据与完整报告），完全离线，不请求后端。Vite 中间件只把 `/runs/*` 重写到 `report.html`，`/` 保持入口页。
- 不带 `fixture` 时走真实接口 `GET /api/runs/{runCode}`；仅 dev 模式下网络错误或 5xx 才回退 fixture（404 不回退，避免把「run 不存在」伪装成数据）；生产构建不包含任何 fixture 自动回退逻辑。

### 5.2 构建与产物回灌

```powershell
npm.cmd run build      # 先 vue-tsc -b 类型检查，再 vite build
```

- 产物直接写入 `../src/main/resources/static/`：双入口 `index.html`、`report.html`，公共哈希资源目录 `report-assets/`（带内容 hash 的 JS/CSS/woff2 字体），以及 `fixtures/`（从 `frontend/public/fixtures/` 拷贝）。
- `vite.config.ts` 设置 `emptyOutDir: false`，构建不会清空 `static/` 下纳入版本管理的其他文件；入口 HTML 与同名 hash 资源会被覆盖。当前仓库只保留两个入口实际引用的一套 hash 产物；若多次构建后 `report-assets/` 残留旧 hash 的 JS/CSS 与字体，确认两个 HTML/CSS 均无引用后可手工清理。
- Maven 未集成 node 插件：`static/` 下的构建产物已纳入 git，clone 后直接 `mvn -o spring-boot:run` 或 `mvn -o package` 即可访问 Vue 入口与报告页；只有修改了 `frontend/` 下源码或入口 HTML 才需要本机 Node 20+ 与 npm 重新执行上面的 build，并把产物变更一并提交。
- 生产路由：`/` 直接由 `static/index.html` 引导 `EntryView.vue`；`/runs/{runCode}` 由 `WebConfig` forward 到 `/report.html`（History 路由，支持硬刷新与直接访问）。

### 5.3 前端验证基线（RH-20261217-0020 真实快照）

主报告页表达的核心叙事：阶段耗时轨道（按 `stageTrack` 真实段数动态渲染，RH-0020 为 6 段而非固定 5 段）、服务端/客户端 QPS 掉点与恢复曲线（可键盘操作的秒级 scrubber）、MDL 排队峰值（真实序列仅 `41030 ms` 一个非零点，峰值 8）、语句级结论与完整证据链、以及 `actualAlgorithm=UNKNOWN` / `judgementStatus=UNAVAILABLE` 时「判定不可用」的显式视觉表达（不猜测 COPY/INPLACE；`TABLE_ID` 变化仅表述为「表被重建」）。

已用 Playwright + Chromium 对构建前源码（Vite dev + fixture）完成核查：控制台无 error/4xx/5xx；三个图表 Tab 与 scrubber 键盘方向键可用；SectionNav 滚动高亮与点击锚点正确；复制按钮、`<details>` 折叠（含完整 `sql_mode`）正常；文本对比度达 WCAG AA；`prefers-reduced-motion: reduce` 下入场与曲线描绘动画全部直接就位；390 px 视口无页面级横向滚动（宽表格与 subnav 在各自滚动容器内横滑）。

---

## 6. 真实截图与证据文档

以下截图均来自真实 run，无设计稿、无模拟数据：首屏两张来自演示批次 `RH-20261218-0006` 的 R1 轮；其余三张来自同一批次的报告页与提交入口。

<p align="center">
  <img src="docs/evidence/entry-workload-panel.png" alt="提交入口：3 轮重复测量、sysbench 负载参数 45 秒/预热 10 秒/8 线程与高级参数" width="920" />
</p>

- **提交入口 / 负载配置**：重复测量默认 3 轮（同一 ChangeSet / seed / 参数，每轮全新一次性克隆串行；允许 1–5 轮，n<3 时只给中位数与区间）；负载测量面板配置 sysbench 直连克隆实例（`durationS=45`、`warmupS=10`、`threads=8`，脚本 `orders_read_write`、`interval=1s`、`seed=42`），右侧为证据契约与最近运行列表。

<p align="center">
  <img src="docs/evidence/statement-probe-evidence.png" alt="语句与证据：INSTANT 探针 errno 1845 服务端原文、INPLACE/COPY 探针成功、TABLE_ID 1075 到 1082 与 INPLACE_REBUILD 判决" width="920" />
</p>

- **语句级证据链**：`ALGORITHM=INSTANT` 探针返回 errno 1845 与服务端原文 `ALGORITHM=INSTANT is not supported for this operation. Try ALGORITHM=COPY/INPLACE.`；`ALGORITHM=INPLACE, LOCK=NONE` 与 `ALGORITHM=COPY` 探针成功。`TABLE_ID 1075 → 1082` 只表述为「表被重建」，算法细分依据 stage 序列与探针 message 判为 `INPLACE_REBUILD`（不靠 TABLE_ID 猜 COPY/INPLACE）；下方为 binlog 字节证据与可逆性结论（`REVERSIBLE_REBUILD`，结论绑定完整会话 `sql_mode`）。

<p align="center">
  <img src="docs/evidence/repeat-statistics.png" alt="重复测量汇总：3 轮原始观测与中位数、最小、最大、极差、样本标准差" width="920" />
</p>

- **重复测量统计**：3 轮原始观测逐轮保留测量时刻（含时区偏移），汇总给出中位数 / 最小 / 最大 / 极差 / 样本标准差（分母 n−1）；极差为最大值减最小值，n<3 时按协议不输出离散度结论，只保留中位数与区间。

延伸文档：

- [`docs/design-system.md`](docs/design-system.md)：报告页设计系统与诚实数据表达规范（状态语义、H1–H4 判决、图表口径、`sql_mode` 绑定、无障碍基线）。
- [`docs/decisions/2026-12-19-metric-sample-drop-and-orphan-reaper.md`](docs/decisions/2026-12-19-metric-sample-drop-and-orphan-reaper.md)：删除死表 `metric_sample` 的定性证据与未来时序落库方案；标签化孤儿回收器的安全模型、审计字段与测试矩阵。
- [`docs/benchmarks/clone-tax-comparison.md`](docs/benchmarks/clone-tax-comparison.md)：CLONE 共享命名卷直写消除 datadir 搬运税的同机配对实测（`datadirPrepareMs` 9588 → 343 ms，−96.4%），含完整环境指纹、降级实测与被否方案。
- [`docs/benchmarks/warm-datadir-paired-benchmark.md`](docs/benchmarks/warm-datadir-paired-benchmark.md)：LOGICAL 路径预热 datadir 模板的配对实测（`startContainerMs` 25734 → 5442/5701 ms），含口径边界、模板过期保护与 CLONE→LOGICAL 组合降级验证。
