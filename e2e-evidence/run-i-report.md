# 数据库变更预演报告 RH-20261217-0016

- 编排状态：**SUCCEEDED**　结论级别：**MEASURED**　判决可用性：**AVAILABLE**
- 生成时间：2026-12-17T10:31:23.522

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

- 克隆模式：请求 **CLONE** → 实际 **LOGICAL**
- ⚠️ 降级原因：CLONE 主路径失败[CLONE_STAGE_NOT_MOUNTED] donor slice-src 内不存在共享克隆卷挂载点 /nonexistent-stage；请用更新后的 scripts/setup-source.ps1 重建 slice-src（需 -v <stageVolume>:/nonexistent-stage），或接受本次自动降级 LOGICAL；已按 app.clone.logical-fallback=true 降级 LOGICAL
- 行数：100000；落地 data/index：8929280 / 5816320 B；tableToPoolRatio=0.0275
- 耗时：总 33711 ms（起实例 27018 / 逻辑克隆 6541 / 校验 152）
- 校验：countMatch=true，checksumMatch=true

## 执行前长事务预检（innodb_trx）

- 状态：**CLEAN**；阈值 3 s；命中=false；DDL 阻断=false；演练夹具=false
- 警告：innodb_trx 无持续 >= 3s 的事务

## 语句判决

### #1 APPLIED

```sql
ALTER TABLE exp3.orders ADD COLUMN channel VARCHAR(16) NOT NULL DEFAULT ''
```

- 执行：APPLIED，客户端耗时 91 ms
- 重建判定：**rebuilt=NO**，actualAlgorithm=INSTANT，judgementStatus=AVAILABLE
- TABLE_ID：before=1068 / after=1068 / aggregatedPartitions=false
- stage：stage/sql/altering table → stage/sql/committing alter table to storage engine
- binlog DDL 自身：239 B（binlog.000002:6447872 → binlog.000002:6448111）
- 可逆性：REVERSIBLE_METADATA，reversible=true

## 复现与指纹

- fingerprint sha256：`99617c0abd7bd7166dd2be350fbf37da7405fb87bb388f2bed0128ac2002dd92`
- 复现命令：`rehearse --run RH-20261217-0016 --seed 42`
