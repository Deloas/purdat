# DB Rehearsal · VS-1

数据库变更预演第一个垂直切片的可运行实现：粘贴 3 条确定性失败批次，程序起一次性 MySQL 8.0 容器、逻辑克隆 10 万行 `orders`、按序真跑语句并产出四套状态分离的报告 JSON，持久化到元数据库 6 张表。

技术栈：Java 21 + Spring Boot 3.5.0 + Maven；前端为零构建原生 HTML/JS（Spring Boot 直接托管静态资源，无需 npm）。已在 Windows + Docker Desktop（WSL2）、JDK 21.0.10、Maven 3.9.14、`mysql:8.0.46` 上实测。

---

## 1. 起依赖：slice-src 源库与 rehearsal-meta 元数据库

需要本机可用的 Docker CLI 与 Docker Engine。

### 1.1 源库 slice-src（端口 13306，只读基准，程序不会对它执行变更 DDL）

在仓库根目录或本目录执行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File <repo-root>\scripts\setup-source.ps1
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
cd <repo-root>

# 开发运行（依赖已缓存时用 -o 离线；新机器去掉 -o）
mvn -o spring-boot:run
```

启动后浏览器打开 <http://localhost:18080/> 。首页即粘贴 + 解析预览 + 高级参数（seed / sql_mode / 声明基线 hash）+ 最近运行表；报告页路由为 `/runs/{runCode}`，支持直接访问与硬刷新（后端有 SPA forward）。

也可以打 jar 运行：

```powershell
mvn -o -DskipTests package
java -jar target\db-rehearsal-0.1.0.jar
```

单元测试（80 个纯 JUnit5 用例，覆盖 AC-7 切分 fixture、H1 聚合、1845/1846 message 解析、探测 SQL、重建判决、binlog 增量、指纹稳定性、克隆路径/命名规则、CLONE→LOGICAL 路由降级编排、长事务预检与 MDL 结论）：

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

## 3. 复现 AC-1（确定性失败批次，约 40 秒）

### 3.1 操作

1. 确认 `slice-src`、`rehearsal-meta` 两个容器在运行，应用已在 18080 启动。
2. 打开 <http://localhost:18080/>。粘贴框已预填下面固定 3 条（也可手工粘贴）：

   ```sql
   ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';
   ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';
   CREATE TABLE slice_should_skip (id INT PRIMARY KEY);
   ```

3. 保持高级参数默认：目标 `local-docker-80`、`seed=42`、sql_mode 留空（自动抓取源实例会话值，脚本内任何 `SET sql_mode` 都会被忽略）、模式固定「全量（逻辑克隆）」。
4. 点 **「全量克隆并真跑」**。约 40 秒后进入报告页。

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
- MDL/长事务实测场景与 VS-2 批次证据见 `e2e-evidence/run-a…run-i` 与 `e2e-evidence/app-log-excerpt.txt`。
