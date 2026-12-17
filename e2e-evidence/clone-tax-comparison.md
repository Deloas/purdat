# CLONE datadir 搬运税治理：改造前后同指标对比（VS-2.1）

- 日期：2026-12-17
- 场景：`run-a-request.json`（对 `exp3.orders` 执行 1 条 `ALTER TABLE ... ADD COLUMN channel VARCHAR(16) NULL`），同一 donor 数据（100000 行，`CHECKSUM=1479336222`，迁移前后一致）
- 代码：改造前 = commit `aa582cb`（VS-2）；改造后 = 工作区 VS-2.1 改动（共享命名卷直写）
- 串行纪律：三次 run（0014/0015/0016）顺序执行，测量期间机器上只有 fixture 容器 `slice-src`、`rehearsal-meta` 与当次一次性实例；无 sysbench、无并行压测/导入/DDL 计时

## 1. 结论速览

| 指标（同一请求、同一数据、同一机器） | 改造前 RH-20261217-0014 | 改造后 RH-20261217-0015 | 变化 |
|---|---:|---:|---:|
| `datadirPrepareMs`（搬运/放权/清 auto.cnf 段） | **9588 ms** | **343 ms** | **−9245 ms / −96.4%** |
| `clone.durationMs`（克隆段合计） | 13849 ms | 4312 ms | −9537 ms / −68.9% |
| run 总耗时 `rehearsal_run.duration_ms` | **17636 ms** | **8698 ms** | **−8938 ms / −50.7%** |
| `physicalCloneMs`（CLONE 语句本身） | 738 ms | 719 ms | 持平（符合预期，瓶颈本就不在 CLONE） |
| `startContainerMs`（一次性实例启动+就绪） | 3330 ms | 3057 ms | 持平 |
| `verifyMs`（ANALYZE + COUNT/CHECKSUM） | 193 ms | 193 ms | 持平 |
| 行数 / CHECKSUM 校验 | count=true checksum=true | count=true checksum=true | 正确性未退化 |

上一轮手工证据 `run-a-view.json`（RH-20261217-0007，旧中转路径）记录的 `datadirPrepareMs=12073`、`physicalCloneMs=923`、run 总 21048 ms，与本次改造前复测同量级；本轮对比统一采用同机、同请求、同数据的 0014 → 0015 配对，避免跨天环境漂移。

## 2. 环境指纹（AGENTS.md 纪律 2，字段齐全）

| 字段 | 值 |
|---|---|
| MySQL 版本 | 8.0.46（mysql:8.0 官方镜像，MySQL Community Server - GPL） |
| `innodb_buffer_pool_size` | donor 与一次性实例均 536870912 B（512 MiB） |
| `innodb_flush_method` | `fsync`（报告 environment.flushMethod） |
| `innodb_io_capacity` | 200（默认；未在命令行覆盖） |
| 磁盘类型 | Samsung MZVL21T0HCLR-00BH1，1 TB **NVMe SSD**（Windows `Get-PhysicalDisk`：MediaType=SSD, BusType=NVMe；E: 盘在 Disk 0） |
| 容器/存储后端 | Docker 29.9.2 + Docker Desktop WSL2（仅 `docker-desktop` WSL 发行版）；命名卷位于 WSL2 ext4 VHDX |
| 并发度 | 1 个预演 run 串行；CLONE 为单会话本地克隆；测量期间无其它压测容器 |
| `sql_mode` | `ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,NO_ZERO_IN_DATE,NO_ZERO_DATE,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION`（来自 `/api/target` 与会话实测） |

旧路径的 9.6–12.1 s 搬运税成因：`docker cp donor:/tmp/rh-clone-* → Windows 宿主 target/clone-stage`（跨 9p/virtiofs 写 NTFS）→ 起 helper 命名卷 → 再 `docker cp` 进卷 → `cp -a` + 对 128 MB 数据递归 `chown -R`。数据本身只有约 128 MB，税在 Windows 宿主中转与递归元数据操作，不在磁盘带宽（NVMe）。

## 3. 改造方案：共享命名卷直写，绕开宿主中转

fixture `slice-src` 重建为两个命名卷（`scripts/setup-source.ps1` 已更新，幂等可复用）：

- `slice-src-data → /var/lib/mysql`：donor datadir（由旧匿名卷 `ff8614e0…` 在 WSL VM 内 `cp -a` 迁移，复制耗时 1816 ms；迁移前后 `@@server_uuid=ef18467c-f9e7-11f1-9063-d6069a3029be`、COUNT=100000、CHECKSUM=1479336222 完全一致）
- `slice-clone-stage → /clone-target`：**共享克隆卷**

新 CLONE 路径（`PhysicalCloneProvisioner`）：

1. 前置检查 donor 在线、`/clone-target` 存在、空卷根幂等 `chown 999:999` 并用 999 身份做写探针、目标末级目录 `rh-clone-<suffix>` 必须不存在、clone 插件 ACTIVE、账号有 BACKUP_ADMIN；
2. donor 内直接执行 `CLONE LOCAL DATA DIRECTORY='/clone-target/rh-clone-<suffix>'`——数据由 mysqld 写在命名卷上，**不经过 Windows 宿主，也不经过第二个 mysqld**；
3. donor 内 `rm -f .../auto.cnf mysqld.pid mysql.sock mysql.sock.lock` 并复查 auto.cnf 确已删除（server_uuid 冲突处理闭环）。文件本就是 mysql(999) 写出，**无需 chown**；
4. 一次性实例 `rh-run-<suffix>` 把同一 `slice-clone-stage` 挂到 `/var/lib/mysql`，以 `--datadir=/var/lib/mysql/rh-clone-<suffix>` 启动（datadir 已初始化，不传 `MYSQL_ROOT_PASSWORD`），另加显式唯一 `--server-id` 双保险；
5. 沿用 `LogicalCloner.verify`：先 `ANALYZE TABLE` 再读 `information_schema` 统计，并做 COUNT/CHECKSUM 比对。

销毁只 `docker rm -f` 测量容器并在 donor 内 `rm -rf /clone-target/rh-clone-<suffix>`；共享卷是 fixture 资源，随 slice-src 保留。

## 4. 正确性检查一项未牺牲

| 既有检查 | 改造后落点 | RH-0015 证据 |
|---|---|---|
| 目标目录必须不存在 | 步骤 1 `test -e donorDir`，存在即 `CLONE_TARGET_EXISTS`，不做危险递归删除 | 每次 run 使用唯一 suffix，前置通过 |
| `mysql.ibd` 存在性校验 | CLONE 后 `test -f donorDir/mysql.ibd`，缺失报 `CLONE_TARGET_EMPTY`（旧坑：静默空目录） | physicalCloneBytes=128320857，标记存在 |
| server_uuid 冲突处理 | 删 auto.cnf 后再 `test -e` 反向断言；另设唯一 server-id | 启动成功且 CHECKSUM 一致；手工 spike 中克隆实例 UUID 变为 `01060f8e-fa03-11f1-b309-0ea2a53d83dc` ≠ donor |
| ANALYZE 后再读统计 | `LogicalCloner.verify` 未改，先 ANALYZE 再读 I_S | verifyMs=193，data/index 8929280/5816320 B 正常落库 |
| 行数/CHECKSUM | verify 全量比对 | countMatch=true，checksumMatch=true |

## 5. 失败自动降级 LOGICAL 实测（RH-20261217-0016）

故意以 `--app.clone.donor-clone-base=/nonexistent-stage` 覆盖启动（模拟旧 fixture 未挂共享卷/路径方案不成立），同一请求：

- 结果 **SUCCEEDED**，`requestedMethod=CLONE → actualMethod=LOGICAL`；
- 降级原因落库/入报告：`CLONE 主路径失败[CLONE_STAGE_NOT_MOUNTED] donor slice-src 内不存在共享克隆卷挂载点 /nonexistent-stage …；已按 app.clone.logical-fallback=true 降级 LOGICAL`；
- LOGICAL 路径 `logicalCloneMs=6541`、`startContainerMs=27018`（冷初始化）、run 总 37758 ms，verify 仍 count=true/checksum=true。

即路径方案不成立时不会整体失败，自动回退 VS-1 逻辑克隆。对应编排级单测 `RoutingCloneProvisionerTest`（4 例：成功不降级、失败带原因降级、关开关原异常抛出、显式 LOGICAL 绕过）。

## 6. 被否方案与限制（如实记录，不硬凑数字）

- **远程 `CLONE INSTANCE FROM` 直写命名卷**：手工 spike 验证技术可行——配 `clone_valid_donor_list='slice-src:3306'` 后，`CLONE INSTANCE … DATA DIRECTORY='/clone/spike1'` 734 ms 完成，mysql.ibd 与属主正确，换容器以子目录 datadir 启动后 COUNT/CHECKSUM 一致、UUID 重新生成。**但该方案必须先冷启一个完整 recipient mysqld**（本机实测约 16 s 初始化），这笔额外冷启会吃掉甚至超过省去的搬运税，端到端不优于共享卷直写，因此未并入主路径。spike 的容器/卷/网络已全部删除；上述 734 ms/16 s 为手工观察值，非正式计时基准，不进入对比结论。
- **WSL2 原生路径**：Docker Desktop 只有 `docker-desktop` 专用发行版，无普通用户发行版；命名卷本身已位于 WSL2 ext4 VHDX（原生路径），共享卷方案等价于「WSL2 原生路径」且无需用户额外维护发行版。
- **残留的宿主中转代码路径已删除**：`staging-dir`/hostStage/helper 容器/递归 chown 相关字段与配置移除（git 历史 `aa582cb` 可回溯）；`app.clone.donor-clone-base` 仍可覆盖为 `/tmp` 等 donor 内路径，但前置写探针/目录校验会决定其是否成立，不成立即降级。

## 7. 复现

```powershell
# 1. 重建/更新 fixture（幂等；已存在则复用并对缺失挂载告警）
powershell -File rehearsal/scripts/setup-source.ps1

# 2. 启动应用
cd rehearsal; mvn -o spring-boot:run

# 3. 提交与 run-a 相同的请求，轮询后查看 report.clone 与 rehearsal_run.duration_ms
curl.exe -s -X POST http://localhost:18080/api/runs -H "Content-Type: application/json" `
  --data-binary "@e2e-evidence/run-a-request.json"
```

## 8. 证据文件

- 改造前：`target/before-view.json`（RH-20261217-0014，构建产物目录，不入库）；元库 `rehearsal_run` 0014 行 duration_ms=17636
- 改造后：`run-h-request.json` / `run-h-view.json` / `run-h-report.md` / `run-h.code`（RH-20261217-0015）
- 降级：`run-i-request.json` / `run-i-view.json` / `run-i-report.md` / `run-i.code`（RH-20261217-0016）
