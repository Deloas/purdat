# 决策记录：删除 `metric_sample` 死表；新增标签化孤儿回收器

- 日期：2026-12-19
- 范围：`rehearsal` 后端（Spring Boot 3 / Java 21 / Flyway / JUnit 5）
- 关联缺口：① `metric_sample` 表疑似死表；② 硬崩溃（强杀 JVM/断电）后无残留清理

---

## 一、`metric_sample`：定性为死表，选择删除（不接线）

### 1. 现象

- `MetaStore.insertMetricSample(...)` 在 `src/main` 与 `src/test` 内**零调用方**；
- 表 `metric_sample` 自 bootstrap 提交 `ed7a973`（feat: bootstrap DDL rehearsal workbench）随 `V1__init.sql` 一次性落地，此后没有任何迁移或代码读写它；
- 报告顶层 `Report.timeline`（对应 JSON 字段 `timeline`）在 `ReportAssembler` 中恒被装配为 `List.of()`，前端时间轴为空态。

### 2. 判断依据（设计意图 vs 实际演进）

1. **V1 注释表达的是原始设想，不是现行契约。**
   `V1__init.sql` 第 112 行注释为「时序曲线，100–200ms 采样（slice 可不写）」，同文件头注释把 `metric_sample` 列为规格 §2 的 6 张表之一。它是规格 DDL 原文落地，不代表实现真的按 100–200ms 采集并落库。
2. **真实曲线走的是另一条更丰富的内存时序。**
   QPS_IMPACT 场景的服务端采样器 `DbMetricsSampler` 以 1s 间隔产出 `DbMetricsSampler.Point`（`offsetMs / qps / tps / threadsConnected / threadsRunning / mdlPending / lockWaits / complete`），经 `WorkloadEvidence.points` 由 `ReportAssembler` 映射为 `report_json.workloadImpact.series` 的 `WorkloadPoint`，前端三条曲线（QPS/线程/MDL 与锁等待）全部读这里。
3. **旧表 schema 装不下真实数据，口径也不一致。**
   `metric_sample` 只有 `seq / t_offset_ms / mdl_queue_len / qps / p50_ms / p99_ms / threads_running`：
   - 缺 `tps`、`threadsConnected`、`lockWaits`、`complete`，无法独立复算现行曲线；
   - `p50/p99` 在现系统里属于 **sysbench 客户端 interval 口径**（`SysbenchOutputParser`），不是服务端采样点字段，强行把两者塞进同一行需要二次加工/对齐，必然产生口径漂移；
   - 100–200ms 采样频率在实现中不存在（现行 1s）。
4. **没有读取方。** 全仓 grep 除 V1 DDL、MetaStore 方法与文档外，没有任何 SELECT/报告装配/前端引用。保留一张无人写、无人读、且 schema 与真实时序不匹配的表，会让后来者误以为曲线可从 MySQL 复算，本身就是可信度负债。

### 3. 选择了什么

- 新增 **`V2__drop_metric_sample.sql`**：`DROP TABLE IF EXISTS metric_sample;`。**不修改历史 migration `V1__init.sql`**（Flyway 已在任何环境记录 V1 校验和，改历史会导致 checksum 失败）。
- 删除 `MetaStore.insertMetricSample(...)`，类注释从「6 张表」改为「5 张表」并指向本决策。
- 报告 JSON 结构**不变**：`timeline` 仍为空数组（这是既有契约，前端有空态处理），真实曲线继续只存在 `report_json.workloadImpact.series`。
- 历史文档（README §3.2/§3.3）中「该次运行 `metric_sample=0`」作为 **2026-12-17 那次 V1 时代真实运行的历史观察**保留，并加 V2 删除注记；不篡改历史数字。

### 4. 以后若要做时序落库，正确做法

1. 新开 `V3__*.sql`，表结构**对齐 `Report.WorkloadPoint` / `DbMetricsSampler.Point`**（含 tps、threadsConnected、threadsRunning、mdlPending、lockWaits、complete 等），或直接用一个 `series_json JSON` 列存整段点序列——不要复活 V1 的 p50/p99 混合口径定义。
2. **单一数据源双写**：编排器持有同一份 `List<Point>` 不可变快照，报告装配与落库都从它映射；禁止采样器为落库再跑一遍查询或重新聚合（避免两次采样口径漂移）。建议在 run 终态装配报告的同一事务/同一位置写 `metric_sample`（或新表），并在 `rehearsal_run` 记录 series 的点数与首尾 offset 以便核对。
3. 加「两处数值一致」测试：跑一个内存固定点序列（或 stub sampler），断言 ① `report_json` 反序列化后的 `workloadImpact.series` 与 ② 从新表 SELECT 回来的行，在 offset/qps/各计数字段上逐项相等，并验证点数一致。
4. 落库数据必须能独立复算核对：时间偏移基准（`sysbenchStartOffsetMs` / DDL 起止 offset）与 `sql_mode`、环境指纹同样落库或可由 `rehearsal_run` 关联得到。

---

## 二、硬崩溃残留：标签化孤儿回收器（OrphanReaper）

### 1. 问题

正常路径在编排器 finally 中 `docker rm -f rh-run-*`、`SysbenchWorkloadSource.cleanup` 删 `rh-sb-*` 容器与 `rhbench-*` 网络、`DockerCloneProvisioner.destroy` 删一次性卷。但 JVM 被 `kill -9`、断电或 Docker Desktop 强退后 finally 不执行，残留资源不会被任何现存机制回收。

### 2. 安全模型（最高优先级：绝不误删）

回收器只在**同时**满足以下条件时删除，任一不满足即保留并写审计理由：

1. 资源带标签 `com.maz.rehearsal.owner=purdat`，且值精确匹配；
2. 带 `com.maz.rehearsal.run=<runCode>`（定位不到归属 run 不删）；
3. 创建时间可解析：优先 `docker inspect` 的 `Created`/`CreatedAt`，回退 `com.maz.rehearsal.created_at` 标签；都失败则 fail-closed 保留；
4. 年龄 ≥ 阈值（`app.reaper.stale-after-ms`，默认 30 分钟），且拒绝未来时间戳（时钟漂移）；
5. 归属 run 在**本进程** `RunRegistry` 中已不处于非终态（`SUCCEEDED/FAILED/TIMEOUT/CANCELED` 为终态；repeat 子轮码 `RH-...-R2` 回溯父批次）。

明确禁止：

- **禁止仅按 `rh-run-` / `rh-sb-` / `rhbench-` 名字前缀删除**（名字可伪造、前缀会撞车，且无法判断归属与活性）；
- **不使用任何全局 `docker prune`**（会删掉 slice-src、rehearsal-meta、rh-warm-datadir、slice-clone-stage 等 fixture/他人资源）；
- fixture 资源（`scripts/setup-source.ps1`、`setup-warm-datadir.ps1` 创建）**刻意不打我们的标签**，因此永远不进候选集；
- 清单命令失败、inspect JSON 解析失败：按资源种类 fail-closed 跳过，不产生删除；
- 单个资源删除失败只计数并记录，不中断整轮，下一轮重试。

### 3. 标签注入点（创建即打标）

| 资源 | 创建位置 | 标签来源 runCode |
| --- | --- | --- |
| `rh-run-*` 测量容器（CLONE 主路径） | `PhysicalCloneProvisioner.startClonedContainer` | `CloneRequest.runCode`（repeat 时为子轮码） |
| `rh-run-*` 测量容器（LOGICAL 冷启/预热） | `DockerCloneProvisioner.coldStartArgs/warmStartArgs` | 同上 |
| `rh-run-data-*` 一次性卷 + 卷复制 helper 容器 | `WarmDatadirTemplate.copyToRunVolume` | 同上 |
| `rhbench-*` 自建 bridge 网络 | `SysbenchWorkloadSource.prepare` | `CloneHandle.runCode` |
| `rh-sb-*` prepare/run 一次性容器 | `SysbenchWorkloadSource.sysbenchArgv` | `WorkloadOptions.runCode` |

标签三个键：`com.maz.rehearsal.owner=purdat`、`com.maz.rehearsal.run=<runCode>`、`com.maz.rehearsal.created_at=<UTC ISO-8601>`。所有 docker 调用仍走 `ProcessBuilder` 显式 argv（不经 shell），runCode 另有 `[A-Za-z0-9_.-]+` 白名单纵深校验。

### 4. 调度、配置与审计

- 启动：`ApplicationReadyEvent` 后 `@Async` 异步扫一轮（不阻塞就绪、不拖慢启动）；
- 周期：`@Scheduled(fixedDelayString=${app.reaper.interval-ms:300000})`，上一轮结束后间隔 5 分钟，避免 docker 慢时重叠；方法加 `synchronized`；
- 开关：`app.reaper.enabled` / 环境变量 `ORPHAN_REAPER_ENABLED`（默认 `true`，`false` 时启动轮与定时轮都不执行，且不探测 docker）；
- 其他配置：`ORPHAN_REAPER_INTERVAL_MS`（默认 300000）、`ORPHAN_REAPER_STALE_AFTER_MS`（默认 1800000=30 分钟）、`ORPHAN_REAPER_REAP_VOLUMES`（默认 true，false 时不列出/回收卷）；
- 审计：每个候选资源打印 `KEEP/DELETE/DELETED/DELETE-FAILED` + `kind/id/name/ageMs/running/reason`，每轮打印 `deleted/kept/deleteFailed/scanErrors` 汇总。日志即审计记录（不新增数据库表——回收器本身是兜底设施，不应再依赖 rehearsal-meta 可用性）。

### 5. 升级前历史残留（无标签）怎么办

回收器只认标签，因此**本次升级之前**创建的 `rh-run-* / rh-sb-* / rhbench-*` 残留没有标签，不会被自动回收（这是刻意的安全代价）。确认这些资源不属于任何仍在进行的工作后，由操作员**人工一次性**核对清理，先 inspect 再删，例如：

```powershell
# 先看清楚再动手；确认 Status 与 Labels（老资源 Labels 为空）
docker ps -a --filter "name=rh-run-" --format "{{.ID}} {{.Names}} {{.Status}}"
docker ps -a --filter "name=rh-sb-"  --format "{{.ID}} {{.Names}} {{.Status}}"
docker network ls --filter "name=rhbench-" --format "{{.ID}} {{.Name}}"
# 逐条显式 ID 删除，不要用全局 prune；fixture（slice-src/rehearsal-meta/rh-warm-datadir/slice-clone-stage）不在此列
docker rm -f <id>
docker network rm <id>
```

### 6. 测试覆盖（不依赖真实 Docker）

- `OrphanPolicyTest`（11）：应删（含「Docker 态 running 但 run 已死」）、无 owner、陌生 owner、缺 run、时间不可解析、年龄不足、run 仍活、未来时间戳、存活判定抛异常、null labels；
- `OrphanReaperTest`（9）：三类资源全删、受保护资源零 remove、子轮活性、关闭卷回收、总开关关闭不探测、daemon 不可用整轮跳过、单类清单失败只跳过该类、删除失败计数不中断、扫描顺序；
- `RegistryRunLivenessTest`（4）：未知/非终态/终态、`-R<n>` 子轮码回溯父批次；
- `DockerCliResourceGatewayParseTest`（6）：容器嵌套 `Config.Labels`+`State`、网络/卷顶层标签与 `CreatedAt`、纳秒时间、created_at 标签回退、坏 JSON 抛错 fail-closed、空数组；
- `RehearsalLabelsTest`（3）：argv/map 契约与 runCode 白名单。

合计新增 33 个用例；`mvn -o test` 总计 150 个用例全绿（0 失败 / 0 错误 / 0 跳过）。
