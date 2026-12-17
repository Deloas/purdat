# 数据库变更预演报告 RH-20261217-0012

- 编排状态：**SUCCEEDED**　结论级别：**MEASURED**　判决可用性：**AVAILABLE**
- 生成时间：2026-12-17T09:53:07.805

## 批次结论

> 全部 1 条语句在克隆实例执行成功。

总计 1 · 已生效 1 · 失败 #- · 跳过 0

## 环境与指纹

| 项 | 值 |
|---|---|
| MySQL | 8.0.46 MySQL Community Server - GPL |
| cloneMethod | LOGICAL |
| bufferPool | 536870912 B |
| flushMethod / ioCapacity / changeBuffering | fsync / 200 / all |
| disk | docker-desktop/WSL2 overlayfs, 未独立标定 |
| sql_mode | `ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES,NO_ZERO_IN_DATE,NO_ZERO_DATE,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION` |
| seed | 42 |
| baseline hash | `2cee380c0945abb5360199963ec930c0fa21fe1e8e998326a2c283851cd0eb79` |

## 克隆

- 克隆模式：请求 **LOGICAL** → 实际 **LOGICAL**
- 行数：100000；落地 data/index：8929280 / 5816320 B；tableToPoolRatio=0.0275
- 耗时：总 35316 ms（起实例 28725 / 逻辑克隆 6317 / 校验 274）
- 校验：countMatch=true，checksumMatch=true

## 执行前长事务预检（innodb_trx）

- 状态：**CLEAN**；阈值 3 s；命中=false；DDL 阻断=false；演练夹具=false
- 警告：innodb_trx 无持续 >= 3s 的事务

## 语句判决

### #1 APPLIED

```sql
ALTER TABLE exp3.orders ADD INDEX idx_logical_probe (status, amount)
```

- 执行：APPLIED，客户端耗时 2093 ms
- 重建判定：**rebuilt=NO**，actualAlgorithm=INPLACE_NON_REBUILD，judgementStatus=AVAILABLE
- TABLE_ID：before=1068 / after=1068 / aggregatedPartitions=false
- stage：stage/sql/altering table → stage/innodb/alter table (read PK and internal sort) → stage/innodb/alter table (merge sort) → stage/innodb/alter table (end) → stage/innodb/alter table (read PK and internal sort) → stage/innodb/alter table (merge sort) → stage/innodb/alter table (insert) → stage/innodb/alter table (log apply index) → stage/innodb/alter table (end) → stage/sql/committing alter table to storage engine → stage/innodb/alter table (end)
- 不可用原因：`LOG_APPLY_INDEX_PRESENT` 存在 log apply index，按 INPLACE 非重建处理
- binlog DDL 自身：233 B（binlog.000002:6447590 → binlog.000002:6447823）
- 可逆性：REVERSIBLE_METADATA，reversible=true

## 复现与指纹

- fingerprint sha256：`bf53e2323984ca9acce7602eb5544069a53fadc0696056edafc907c1e00b087b`
- 复现命令：`rehearse --run RH-20261217-0012 --seed 42`
