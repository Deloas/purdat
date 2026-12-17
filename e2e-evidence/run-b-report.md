# 数据库变更预演报告 RH-20261217-0008

- 编排状态：**SUCCEEDED**　结论级别：**MEASURED**　判决可用性：**AVAILABLE**
- 生成时间：2026-12-17T09:39:03.007

## 批次结论

> ⚠️ 第 1 条失败，前 0 条已生效；生产同序执行将留下半成品，DDL 隐式提交、无法整体回滚

总计 1 · 已生效 0 · 失败 #1 · 跳过 0

## 环境与指纹

| 项 | 值 |
|---|---|
| MySQL | 8.0.46 MySQL Community Server - GPL |
| cloneMethod | CLONE |
| bufferPool | 536870912 B |
| flushMethod / ioCapacity / changeBuffering | fsync / 200 / all |
| disk | docker-desktop/WSL2 overlayfs, 未独立标定 |
| sql_mode | `ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,NO_ZERO_IN_DATE,NO_ZERO_DATE,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION` |
| seed | 42 |
| baseline hash | `2cee380c0945abb5360199963ec930c0fa21fe1e8e998326a2c283851cd0eb79` |

## 克隆

- 克隆模式：请求 **CLONE** → 实际 **CLONE**
- 行数：100000；落地 data/index：8929280 / 5816320 B；tableToPoolRatio=0.0275
- 耗时：总 17277 ms（起实例 3595 / CLONE LOCAL 700 ms / 克隆体积 128317311 B（含 110-190MB 固定税，不含 binlog/redo） / datadir 准备 12691 ms / 校验 291）
- 校验：countMatch=true，checksumMatch=true

## 执行前长事务预检（innodb_trx）

- 状态：**SCENARIO**；阈值 3 s；命中=true；DDL 阻断=false；演练夹具=true
- 警告：执行前预检发现 1 个持续 >= 3s 的未提交事务；其持有的元数据锁会使 DDL 排队，DDL 排他锁请求还会阻塞队列后续查询。 当前为显式 MDL_LOCK_WAIT 演练，该长事务为预期夹具，继续执行并采集真实等待证据。

| trx_id | 线程 | 年龄(s) | 状态 | 持锁行 | 修改行 | 语句 |
|---|---|---|---|---|---|---|
| 2404 | 11 | 4 | RUNNING | 1 | 0 |  |

## MDL / 锁等待场景（VS-2）

- 目标：`exp3`.`orders`（语句 #1）；lock_wait_timeout=3 s
- 持锁线程：11；年龄约 4 s；持锁 SQL：`SELECT * FROM `exp3`.`orders` LIMIT 1 FOR UPDATE`
- DDL 等待：客户端实测 **4 ms**；触发 lock wait timeout=false；errno=1072；SQLSTATE=42000
- 错误原文：`Key column 'channel' doesn't exist in table`
- PENDING MDL 峰值：0
- 旁路探针：`SELECT COUNT(*) FROM `exp3`.`orders``；完成=true；实测 21 ms
  - 旁路 SELECT 在 21ms 内返回（COUNT(*)=100000）；该窗口内未复现后续查询被阻塞

> 结论：DDL 在克隆实例上等待表级元数据锁（MDL）约 4ms（会话 lock_wait_timeout=3s），未触发 1205 超时（errno=1072；可能在超时前获得锁或遇到其他错误，需以原始 message 为准）。 performance_schema.metadata_locks 采样到 PENDING MDL 请求峰值 0。 旁路探针在 21ms 内返回，本次窗口未实测到后续查询阻塞（机制上排他请求等待期间仍会阻塞新到请求，以 DDL 等待与 PENDING 采样为准）。 本场景仅单 DDL + 单探针，未引入 sysbench/QPS 负载（属下一阶段 VS-3）。

## 语句判决

### #1 FAILED

```sql
ALTER TABLE exp3.orders ADD INDEX idx_channel (channel)
```

- 执行：FAILED，客户端耗时 4 ms，errno=1072，SQLSTATE=42000
- 错误原文：`Key column 'channel' doesn't exist in table`
- 重建判定：**rebuilt=UNKNOWN**，actualAlgorithm=UNKNOWN，judgementStatus=UNAVAILABLE
- TABLE_ID：before=1071 / after=1071 / aggregatedPartitions=false
- 不可用原因：`DDL_FAILED` 语句未成功执行，无重建证据
- binlog DDL 自身：0 B（binlog.000001:3227 → binlog.000001:3227）
- 可逆性：UNKNOWN，reversible=null

## 复现与指纹

- fingerprint sha256：`59d5806c836a1b02b55d19043114dce9cc724f0fb08db5bce227e1021073f108`
- 复现命令：`rehearse --run RH-20261217-0008 --seed 42`
