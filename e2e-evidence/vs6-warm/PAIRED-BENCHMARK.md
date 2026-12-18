# VS-6 预热 datadir：改造前后配对实测

测量时间：2026-12-18 11:11–11:31（UTC+8）。测量期间串行单 run（编排层 `GET_LOCK('db_rehearsal_bench', 0)`），无并行压测、导入或 DDL 计时（AGENTS 规则 1）。原始响应逐字存档于本目录 `before-*.json` / `after-*.json` / `clone-fallback-warm.json`，测量脚本为 [`pair_measure.py`](pair_measure.py)。

## 1. 环境指纹（全部 6 个 run 一致）

| 字段 | 值 |
|---|---|
| MySQL | `8.0.46`，`MySQL Community Server - GPL`（镜像 `mysql:8.0`，imageId `sha256:7dcddc01f13bab2f15cde676d44d01f61fc9f99fe7785e86196dfc07d358ae2b`） |
| `innodb_buffer_pool_size` | 536870912 B（512 MiB；run 实例启动参数同源配置） |
| `innodb_flush_method` | `fsync` |
| `innodb_io_capacity` | 200 |
| `innodb_change_buffering` | `all` |
| 磁盘 | `docker-desktop/WSL2 overlayfs, 未独立标定`（Docker 29.9.2，storageDriver `overlayfs`，root `/var/lib/docker`；宿主物理盘为 SAMSUNG MZVL21T0HCLR-00BH1 NVMe SSD 1TB，未做裸盘标定，故报告磁盘字段保持诚实口径） |
| 并发度 | **1**（一次只跑一个 run；本文无 sysbench/QPS 数字） |
| 源库 | `slice-src` 容器 `13306->3306`，`exp3.orders` 100000 行，COUNT/CHECKSUM 基准 `100000=100000` / `1479336222=1479336222` |
| sql_mode | `ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,NO_ZERO_IN_DATE,NO_ZERO_DATE,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION` |
| 预热模板卷 | `rh-warm-datadir`（仅 MySQL 系统库的干净 datadir + `.rh-warm-template.properties` marker） |

请求体完全相同（前端 `EXAMPLE_SQL` 同款 3 条，seed=42）：

```sql
ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';
ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web';
CREATE TABLE slice_should_skip (id INT PRIMARY KEY);
```

该批次的确定性结果：#1 APPLIED（INSTANT，87–100 ms 级）、#2 FAILED errno=1060、#3 SKIPPED（首败即停）。

## 2. 配对总表（同机同请求，VS-5 旧代码 vs VS-6 新代码）

| 口径 | 改造前 LOGICAL 冷启 RH-0004 | 改造后 warm #1 RH-0007 | 改造后 warm #2 RH-0008 | 改造前 CLONE RH-0005 | 改造后 CLONE RH-0009 |
|---|---:|---:|---:|---:|---:|
| 客户端墙钟到终态 | **37676 ms** | **17465 ms** | **17283 ms** | 10223 ms | 11249 ms |
| 元数据库 `duration_ms`（dbDuration） | 36626 ms | 16502 ms | 16605 ms | 9330 ms | 10465 ms |
| `startContainerMs`（上报口径，见 §4） | **25734 ms** | **5442 ms** | **5701 ms** | 2994 ms | 3309 ms |
| 逻辑搬数 `logicalCloneMs` | 5935 ms | 5952 ms | 6136 ms | — | — |
| CLONE LOCAL `physicalCloneMs` | — | — | — | 689 ms | 815 ms |
| `datadirPrepareMs` | — | — | — | 296 ms | 413 ms |
| 校验 `verifyMs` | 241 ms | 151 ms | 291 ms | 181 ms | 320 ms |
| 克隆段合计 `clone.durationMs` | 31910 ms | 11545 ms | 12128 ms | 4160 ms | 4857 ms |
| `EXECUTE` 阶段 | 4439 ms | 4674 ms | 4245 ms | 3387 ms | 3331 ms |
| COUNT / CHECKSUM | match / match | match / match | match / match | match / match | match / match |
| `actualMethod` | LOGICAL | LOGICAL | LOGICAL | CLONE | CLONE |

### 2.1 LOGICAL 路径改善

- `startContainerMs`：25734 → 5442 / 5701 ms，**−78.9% / −77.8%**。
- 客户端墙钟：37676 → 17465 / 17283 ms，**−53.6% / −54.1%**。
- dbDuration：36626 → 16502 / 16605 ms，**−54.9% / −54.7%**。
- 逻辑搬数本体（约 6 s）与 EXECUTE（约 4.3–4.7 s）没有被优化也不可能被预热优化：预热只消除 `mysqld --initialize` 冷启税，不碰数据搬运与 DDL 执行。

### 2.2 CLONE 主路径无回归

RH-0005 → RH-0009：墙钟 10223 → 11249 ms、CLONE LOCAL 689 → 815 ms、`startContainerMs` 2994 → 3309 ms，均为同量级单次样本波动（约 +10%）。**样本量 n=1/组，不做统计回归或提升结论**；可以确认的是：

- `actualMethod` 仍为 `CLONE`，共享命名卷 `slice-clone-stage` 直写语义未变（`CLONE LOCAL DATA DIRECTORY='/clone-target/rh-clone-<suffix>'`，一次性实例以卷内子目录为 `--datadir`）；
- `physicalCloneBytes=128315671`、COUNT/CHECKSUM 一致；
- CLONE 容器/目录/卷由 `PhysicalCloneProvisioner` 与既有清理逻辑回收，VS-6 改动没有触碰该路径代码。

## 3. CLONE → warm LOGICAL 组合降级（RH-0010）

另起临时后端实例（:18081），覆盖 `--app.clone.donor-clone-base=/clone-target-missing`（不动、不重建 `slice-src` 的真实 `/clone-target` 挂载），提交 `cloneMethod=CLONE`：

- 路由先执行真实前置检查，返回原因码 `CLONE_STAGE_NOT_MOUNTED`，`RoutingCloneProvisioner` 按 `logical-fallback=true` 降级；
- `actualMethod=LOGICAL`，降级原因逐字存入 `clone.fallbackReason`（见 [`clone-fallback-warm.json`](clone-fallback-warm.json)）；
- 降级后的 LOGICAL 走预热卷：`startContainerMs=5552`、`logicalCloneMs=6061`、`verifyMs=216`、墙钟 18575 ms，COUNT/CHECKSUM 一致；
- run 结束后 `rh-run-rh-20261218-0010` 容器与 `rh-run-data-rh-20261218-0010` 卷均被清理；`slice-src` 的 `/clone-target` 与 `slice-clone-stage` 卷事后检查完好。

结论：预热路径与 CLONE 主路径、CLONE→LOGICAL 降级链可组合，且降级后仍享有预热启动；CLONE 共享卷不会被 LOGICAL 的一次性卷清理误删（`destroy` 以 `actualMethod=LOGICAL` 且句柄携带一次性 `stageVolume` 为双保险）。

## 4. 预热段的诚实口径：2.4 s 在哪、5.4 s 又是什么

实验记录中的「预热 datadir 2.4 s」对应**mysqld 进程启动到就绪**这一段；本次后端日志（:18080 控制台，run 时间线）实测：

| run | marker 探测 | 卷内 `cp -a`（模板→run 卷） | `docker run -d` 返回 → MySQL 就绪 | 建库 `ensureSchema` | 上报 `startContainerMs` |
|---|---:|---:|---:|---:|---:|
| RH-0007 | 929 ms | 1282 ms | 2417 ms（11:28:08.161→10.578） | ≈29 ms | **5442 ms** |
| RH-0008 | 1035 ms | 1409 ms | 2472 ms（11:28:54.130→56.602） | ≈40 ms | **5701 ms** |
| RH-0010（降级） | 1003 ms | 1205 ms | 2513 ms（11:30:55.325→57.838） | ≈38 ms | **5552 ms** |

注意上报字段 `startContainerMs` 的口径是**从 provision 入口到 warm 实例建库完成**，保守包含：marker 探测 helper 容器、`docker volume create`、卷到卷复制（不经 Windows 宿主）、`docker run`、就绪轮询、`CREATE DATABASE IF NOT EXISTS exp3`。因此：

- 可以说「预热 datadir 上 mysqld 就绪约 **2.4–2.5 s**，与历史实验 2.4 s 同量级」；
- **不能**把整段启动准备宣称为 2.4 s，更不能把端到端 run 宣称为 2.4 s——上报的 5.4–5.7 s 才是 API/报告里的可比口径；
- 冷启 RH-0004 的 25734 ms 同为「provision 入口到就绪」口径（含 `mysqld --initialize-insecure`），两组数字口径一致，可直接相减。

模板一次性构建成本：`scripts/setup-warm-datadir.ps1 -Force` 墙钟 **31417 ms**（初始化一个干净 datadir 后优雅 stop）。该成本只在首次/强制重建时发生，产物 `rh-warm-datadir` 作为 fixture 保留。

## 5. 模板过期与基线一致性风险：取舍与保护

**风险**：模板是预初始化的 MySQL 系统表 datadir，可能因镜像更新（`mysql:8.0` 浮动 tag 拉到新小版本）、root 口令变更、系统表损坏而过期；如果错误复用，实例可能起不来或系统表与 mysqld 二进制不匹配。模板**不含** `exp3` 业务库，因此不存在「模板里的业务数据过期导致基线不一致」问题，但仍需防止把过期系统库当干净模板。

已落地的保护（代码见 [`../../src/main/java/com/maz/rehearsal/clone/WarmDatadirTemplate.java`](../../src/main/java/com/maz/rehearsal/clone/WarmDatadirTemplate.java) 与 [`DockerCloneProvisioner.java`](../../src/main/java/com/maz/rehearsal/clone/DockerCloneProvisioner.java)）：

1. **marker 双指纹**：模板根目录 `.rh-warm-template.properties` 记录 `imageId`（`docker image inspect mysql:8.0 --format {{.Id}}`，锁定当前镜像 ID 而非浮动 tag）与 root 口令的 SHA-256（不存明文）。任一不匹配即不复用，自动重建模板卷。
2. **内容探测兜底**：无 marker 但存在 `mysql.ibd` 与 `mysql/` 目录（例如 `setup-warm-datadir.ps1` 预建的卷）时采纳并补写 marker；两者皆无则判定为空卷并重建。
3. **每次复制后删 `auto.cnf`**：保证每个一次性实例 `server_uuid` 唯一，避免克隆实例 UUID 撞车；同时删 `mysqld.pid`/`mysql.sock` 与模板 marker。
4. **业务基线不依赖模板**：warm 实例启动后先 `CREATE DATABASE IF NOT EXISTS exp3`，再由 `LogicalCloner` 从实时 `slice-src` 重新搬运结构与 100000 行，并执行 COUNT + CHECKSUM 双向校验；模板只提供系统库，校验不过 run 即失败，不会产出「看起来成功」的报告。
5. **两级失败回退**：模板探测/复制失败 → 删候选 run 卷、记 `WARM_DATADIR_FALLBACK` warning，回退原生空卷 + `MYSQL_DATABASE` 冷启；warm 启动/就绪/建库任一步失败 → 删容器与候选卷、记 `WARM_START_FAILED_RETRY_COLD`，再用原始 `coldStartArgs` 重试。预热是优化，不是新的单点。
6. **资源生命周期**：每个 run 使用独立一次性卷 `rh-run-data-<suffix>`（模板卷以 `:ro` 挂给复制 helper，从不被 run 实例直接写）；成功/失败路径都在 `finally` 与 provision 内部兜底删除容器和一次性卷。`rh-warm-datadir` 与 `slice-clone-stage` 是长期 fixture，清理脚本/人工不得按 `rh-run-*` 前缀误删。
7. **可关闭**：`app.clone.warm-datadir-enabled=false`（环境变量 `WARM_DATADIR_ENABLED=false`）完全回到 VS-5 冷启路径；`WARM_VOLUME` 可改模板卷名。

**残留取舍（如实记录）**：marker 不记录 MySQL 系统表 catalog 版本号；同一 imageId 内若手工升级/篡改模板卷内容，只能靠第 2 条文件存在性探测与第 4 条搬数校验间接暴露。模板卷按「一次性脚本生成、不手工改动」管理，需要彻底干净基线时重跑 `setup-warm-datadir.ps1 -Force`。

## 6. 复现步骤

```powershell
cd <repo-root>

# 0) 依赖容器：slice-src(13306)、rehearsal-meta(13307) 需在运行
docker ps --filter name=slice-src --filter name=rehearsal-meta

# 1) 一次性构建预热模板（已存在且 marker 匹配时跳过；-Force 强制重建，约 31 s）
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\setup-warm-datadir.ps1

# 2) 启动后端（:18080）
mvn -o spring-boot:run

# 3) 串行测量（一次只跑一个；输出 JSON 与本目录存档同构）
python e2e-evidence\vs6-warm\pair_measure.py --label after-warm-logical --method LOGICAL `
  --out e2e-evidence\vs6-warm\after-warm-logical.json
python e2e-evidence\vs6-warm\pair_measure.py --label after-clone --method CLONE `
  --out e2e-evidence\vs6-warm\after-clone.json

# 4) 组合降级：另起 :18081 指向不存在的 donor 挂载点，再跑 --expect-fallback
mvn -o spring-boot:run '-Dspring-boot.run.arguments=--server.port=18081 --app.clone.donor-clone-base=/clone-target-missing'
python e2e-evidence\vs6-warm\pair_measure.py --base http://localhost:18081 --method CLONE --expect-fallback `
  --label clone-to-warm-logical --out e2e-evidence\vs6-warm\clone-fallback-warm.json
```

`before-*.json` 为 VS-6 改动前同一脚本在 2026-12-18 11:11 测得并归档；代码改动后同脚本的输出字段保持兼容，可直接 diff。
