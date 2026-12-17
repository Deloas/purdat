# 数据库变更预演报告 RH-20261217-0015

- 编排状态：**SUCCEEDED**　结论级别：**MEASURED**　判决可用性：**AVAILABLE**
- 生成时间：2026-12-17T10:28:39.252

## 批次结论

> 全部 1 条语句在克隆实例执行成功。

总计 1 · 已生效 1 · 失败 #- · 跳过 0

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
- 耗时：总 4312 ms（起实例 3057 / CLONE LOCAL 719 ms / 克隆体积 128320857 B（含 110-190MB 固定税，不含 binlog/redo） / 副本清理(auto.cnf/pid/sock) 343 ms / 校验 193）
- 校验：countMatch=true，checksumMatch=true

## 执行前长事务预检（innodb_trx）

- 状态：**CLEAN**；阈值 3 s；命中=false；DDL 阻断=false；演练夹具=false
- 警告：innodb_trx 无持续 >= 3s 的事务

## 语句判决

### #1 APPLIED

```sql
ALTER TABLE exp3.orders ADD COLUMN channel VARCHAR(16) NOT NULL DEFAULT ''
```

- 执行：APPLIED，客户端耗时 81 ms
- 重建判定：**rebuilt=NO**，actualAlgorithm=INSTANT，judgementStatus=AVAILABLE
- TABLE_ID：before=1071 / after=1071 / aggregatedPartitions=false
- stage：stage/sql/altering table → stage/sql/committing alter table to storage engine
- binlog DDL 自身：239 B（binlog.000001:4047 → binlog.000001:4286）
- 可逆性：REVERSIBLE_METADATA，reversible=true

## 复现与指纹

- fingerprint sha256：`b8638e2d89512f414842902ddd2def68e41f3761104970bb1c32b4083b205d66`
- 复现命令：`rehearse --run RH-20261217-0015 --seed 42`
