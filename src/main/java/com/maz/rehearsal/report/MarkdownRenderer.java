package com.maz.rehearsal.report;

import org.springframework.stereotype.Component;

/**
 * 可直接贴 PR 的 Markdown 摘要（规格 §4 markdown / AC-3）：
 * 批次结论横幅语义 + 每条判决 + 关键证据 + 环境指纹 + 复现命令。不写愿景。
 */
@Component
public class MarkdownRenderer {

    public String render(Report r) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 朴数 Purdat · 数据库变更预演报告 ").append(r.runCode()).append("\n\n");
        sb.append("- 编排状态：**").append(r.status()).append("**");
        sb.append("　结论级别：**").append(r.conclusionLevel()).append("**");
        sb.append("　判决可用性：**").append(r.verdictStatus()).append("**\n");
        sb.append("- 生成时间：").append(r.createdAt()).append("\n\n");

        appendMeasurementContext(sb, r);

        if (r.batch() != null) {
            sb.append("## 批次结论\n\n");
            if (r.batch().failedSeq() != null) {
                sb.append("> ⚠️ 第 ").append(r.batch().failedSeq())
                        .append(" 条失败，前 ").append(r.batch().applied())
                        .append(" 条已生效；生产同序执行将留下半成品，DDL 隐式提交、无法整体回滚\n\n");
            } else {
                sb.append("> 全部 ").append(r.batch().total()).append(" 条语句在克隆实例执行成功。\n\n");
            }
            sb.append("总计 ").append(r.batch().total())
                    .append(" · 已生效 ").append(r.batch().applied())
                    .append(" · 失败 #").append(r.batch().failedSeq() == null ? "-" : r.batch().failedSeq())
                    .append(" · 跳过 ").append(r.batch().skipped()).append("\n\n");
        }

        appendRepeatMeasurement(sb, r.repeatMeasurement());

        if (r.environment() != null) {
            Report.Environment e = r.environment();
            sb.append("## 环境与指纹\n\n");
            sb.append("| 项 | 值 |\n|---|---|\n");
            sb.append("| MySQL | ").append(nullToDash(e.mysqlVersion())).append(" ")
                    .append(nullToDash(e.versionComment())).append(" |\n");
            sb.append("| cloneMethod | ").append(nullToDash(e.cloneMethod())).append(" |\n");
            sb.append("| bufferPool | ").append(e.bufferPoolBytes()).append(" B |\n");
            sb.append("| flushMethod / ioCapacity / changeBuffering | ")
                    .append(nullToDash(e.flushMethod())).append(" / ")
                    .append(e.ioCapacity() == null ? "-" : e.ioCapacity()).append(" / ")
                    .append(nullToDash(e.changeBuffering())).append(" |\n");
            sb.append("| disk | ").append(nullToDash(e.disk())).append(" |\n");
            if (r.changeSet() != null) {
                sb.append("| sql_mode | `").append(nullToDash(r.changeSet().sqlMode())).append("` |\n");
                sb.append("| seed | ").append(r.changeSet().seed()).append(" |\n");
                sb.append("| baseline hash | `").append(nullToDash(r.changeSet().baselineSchemaHash())).append("` |\n");
            }
            sb.append("\n");
        }

        if (r.cloneSection() != null) {
            Report.CloneSection c = r.cloneSection();
            sb.append("## 克隆\n\n");
            sb.append("- 克隆模式：请求 **").append(nullToDash(c.requestedMethod()))
                    .append("** → 实际 **").append(nullToDash(c.actualMethod())).append("**");
            if (c.fallbackReason() != null && !c.fallbackReason().isBlank()) {
                sb.append("\n- ⚠️ 降级原因：").append(c.fallbackReason());
            }
            sb.append("\n- 行数：").append(c.rowsCloned())
                    .append("；落地 data/index：").append(c.dataBytes()).append(" / ").append(c.indexBytes()).append(" B");
            if (c.tableToPoolRatio() != null) {
                sb.append("；tableToPoolRatio=").append(String.format("%.4f", c.tableToPoolRatio()));
            }
            sb.append("\n- 耗时：总 ").append(c.durationMs()).append(" ms（起实例 ")
                    .append(c.startContainerMs());
            if ("CLONE".equals(c.actualMethod())) {
                sb.append(" / CLONE LOCAL ").append(c.physicalCloneMs() == null ? "-" : c.physicalCloneMs())
                        .append(" ms");
                if (c.physicalCloneBytes() != null) {
                    sb.append(" / 克隆体积 ").append(c.physicalCloneBytes()).append(" B（CLONE LOCAL 物理拷贝字节，含系统表空间等固定开销，不含 binlog/redo；固定开销随版本与配置变化，不在此写死区间）");
                }
                sb.append(" / 副本清理(auto.cnf/pid/sock) ").append(c.datadirPrepareMs() == null ? "-" : c.datadirPrepareMs())
                        .append(" ms");
            } else {
                sb.append(" / 逻辑克隆 ").append(c.logicalCloneMs());
            }
            sb.append(" / 校验 ").append(c.verifyMs()).append("）\n");
            sb.append("- 校验：countMatch=").append(c.verify().countMatch())
                    .append("，checksumMatch=").append(c.verify().checksumMatch()).append("\n\n");
        }

        if (r.longTransactionPrecheck() != null) {
            Report.LongTrxPrecheck p = r.longTransactionPrecheck();
            sb.append("## 执行前长事务预检（innodb_trx）\n\n");
            sb.append("- 状态：**").append(p.status()).append("**；阈值 ").append(p.thresholdSeconds())
                    .append(" s；命中=").append(p.hit())
                    .append("；DDL 阻断=").append(p.ddlBlocked())
                    .append("；演练夹具=").append(p.scenarioInduced()).append("\n");
            if (p.warning() != null && !p.warning().isBlank()) {
                sb.append("- 警告：").append(p.warning()).append("\n");
            }
            if (p.transactions() != null && !p.transactions().isEmpty()) {
                sb.append("\n| trx_id | 线程 | 年龄(s) | 状态 | 持锁行 | 修改行 | 语句 |\n|---|---|---|---|---|---|---|\n");
                for (Report.LongTrxView t : p.transactions()) {
                    sb.append("| ").append(nullToDash(t.trxId()))
                            .append(" | ").append(nullToDash(t.mysqlThreadId()))
                            .append(" | ").append(t.ageSeconds())
                            .append(" | ").append(nullToDash(t.state()))
                            .append(" | ").append(t.rowsLocked())
                            .append(" | ").append(t.rowsModified())
                            .append(" | ").append(t.query() == null ? "-" : t.query().replace("|", "\\|"))
                            .append(" |\n");
                }
            }
            sb.append("\n");
        }

        if (r.mdlScenario() != null) {
            Report.MdlScenario m = r.mdlScenario();
            sb.append("## MDL / 锁等待场景（VS-2）\n\n");
            sb.append("- 目标：`").append(nullToDash(m.targetSchema())).append("`.`")
                    .append(nullToDash(m.targetTable())).append("`（语句 #").append(m.targetSeq())
                    .append("）；lock_wait_timeout=").append(m.lockWaitTimeoutS()).append(" s\n");
            if (m.holder() != null) {
                sb.append("- 持锁线程：").append(m.holder().mysqlThreadId())
                        .append("；年龄约 ").append(m.holder().trxAgeSecondsAtDdl() == null
                                ? "-" : m.holder().trxAgeSecondsAtDdl() + " s")
                        .append("；持锁 SQL：").append(inlineSql(m.holder().holdSql())).append("\n");
            }
            if (m.ddlWait() != null) {
                Report.MdlDdlWait w = m.ddlWait();
                sb.append("- DDL 等待：客户端实测 **").append(w.waitedClientMs()).append(" ms**；")
                        .append("触发 lock wait timeout=").append(w.lockWaitTimeout())
                        .append("；errno=").append(w.errno() == null ? "-" : w.errno())
                        .append("；SQLSTATE=").append(nullToDash(w.sqlstate())).append("\n");
                if (w.messageRaw() != null && !w.messageRaw().isBlank()) {
                    sb.append("- 错误原文：`").append(w.messageRaw().replace("`", "'")).append("`\n");
                }
            }
            sb.append("- PENDING MDL 峰值：").append(m.peakPendingMdl()).append("\n");
            if (m.blockingProbe() != null) {
                Report.MdlProbe bp = m.blockingProbe();
                sb.append("- 旁路探针：").append(inlineSql(bp.sql())).append("；完成=")
                        .append(bp.completed());
                if (bp.observedMs() != null) {
                    sb.append("；实测 ").append(bp.observedMs()).append(" ms");
                }
                sb.append("\n  - ").append(nullToDash(bp.outcome())).append("\n");
            }
            if (m.conclusion() != null && !m.conclusion().isBlank()) {
                sb.append("\n> 结论：").append(m.conclusion()).append("\n");
            }
            sb.append("\n");
        }

        if (r.workloadImpact() != null) {
            appendWorkloadImpact(sb, r.workloadImpact());
        }

        sb.append("## 语句判决\n\n");
        if (r.statements() != null) {
            for (Report.StatementReport s : r.statements()) {
                sb.append("### #").append(s.seq()).append(" ")
                        .append(s.execution() == null ? s.ddlType() : s.execution().status()).append("\n\n");
                sb.append("```sql\n").append(s.rawSql()).append("\n```\n\n");
                if (s.execution() != null) {
                    sb.append("- 执行：").append(s.execution().status());
                    if (s.execution().elapsedClientMs() != null) {
                        sb.append("，客户端耗时 ").append(s.execution().elapsedClientMs()).append(" ms");
                    }
                    if (s.execution().errno() != null) {
                        sb.append("，errno=").append(s.execution().errno())
                                .append("，SQLSTATE=").append(s.execution().sqlstate());
                    }
                    sb.append("\n");
                    if (s.execution().errorMessageRaw() != null) {
                        sb.append("- 错误原文：`").append(s.execution().errorMessageRaw().replace("`", "'")).append("`\n");
                    }
                }
                if (s.reconstruction() != null) {
                    Report.Reconstruction rec = s.reconstruction();
                    sb.append("- 重建判定：**rebuilt=").append(rec.rebuilt())
                            .append("**，actualAlgorithm=").append(rec.actualAlgorithm())
                            .append("，judgementStatus=").append(rec.judgementStatus()).append("\n");
                    if (rec.tableId() != null) {
                        sb.append("- TABLE_ID：before=").append(nullToDash(rec.tableId().before()))
                                .append(" / after=").append(nullToDash(rec.tableId().after()))
                                .append(" / aggregatedPartitions=").append(rec.tableId().aggregatedPartitions()).append("\n");
                    }
                    if (rec.stageEvents() != null && !rec.stageEvents().isEmpty()) {
                        sb.append("- stage：").append(String.join(" → ", rec.stageEvents())).append("\n");
                    }
                    if (rec.unavailableReasons() != null && !rec.unavailableReasons().isEmpty()) {
                        for (Report.Reason reason : rec.unavailableReasons()) {
                            sb.append("- 不可用原因：`").append(reason.code()).append("` ")
                                    .append(nullToDash(reason.message())).append("\n");
                        }
                    }
                }
                if (s.binlog() != null && s.binlog().ddlSelfBytes() != null) {
                    sb.append("- binlog DDL 自身：").append(s.binlog().ddlSelfBytes()).append(" B（")
                            .append(nullToDash(s.binlog().positionBefore())).append(" → ")
                            .append(nullToDash(s.binlog().positionAfter())).append("）\n");
                }
                if (s.reversibility() != null) {
                    sb.append("- 可逆性：").append(s.reversibility().clazz())
                            .append("，reversible=").append(s.reversibility().reversible()).append("\n");
                }
                sb.append("\n");
            }
        }

        if (r.fingerprint() != null) {
            sb.append("## 复现与指纹\n\n");
            sb.append("- fingerprint sha256：`").append(r.fingerprint().sha256()).append("`\n");
            sb.append("- 复现命令：`").append(r.fingerprint().reproduceCommand()).append("`\n");
        }
        return sb.toString();
    }

    /** VS-3 QPS_IMPACT 章节：结论 → 复现参数 → 指纹 → DDL 窗口 → 峰值/延迟 → 时序 → 原始日志。 */
    private void appendWorkloadImpact(StringBuilder sb, Report.WorkloadImpact w) {
        sb.append("## QPS 影响测量（VS-3）\n\n");
        sb.append("- 结论级别：**").append(nullToDash(w.conclusionLevel())).append("**");
        sb.append("；负载源：").append(nullToDash(w.source())).append(" / ")
                .append(nullToDash(w.script())).append("；sysbench ")
                .append(nullToDash(w.sysbenchVersion())).append("\n");
        if (w.conclusion() != null && !w.conclusion().isBlank()) {
            sb.append("\n> ").append(w.conclusion()).append("\n");
        }

        sb.append("\n### 复现参数\n\n| 项 | 值 |\n|---|---|\n");
        sb.append("| image | `").append(nullToDash(w.sourceImage())).append("` |\n");
        sb.append("| threads（并发度） | ").append(w.threads()).append(" |\n");
        sb.append("| duration / warmup / reportInterval | ").append(w.durationS())
                .append(" s / ").append(w.warmupS()).append(" s / ")
                .append(w.reportIntervalS()).append(" s |\n");
        sb.append("| tables / tableSize / seed | ").append(w.tables()).append(" / ")
                .append(w.tableSize()).append(" / ").append(w.seed()).append(" |\n");
        sb.append("| 目标 | `").append(nullToDash(w.targetSchema())).append("`.`")
                .append(nullToDash(w.targetTable())).append("`（语句 #").append(w.targetSeq()).append("） |\n");
        sb.append("| 恢复判据 | ").append(nullToDash(w.recoveryCriterion())).append(" |\n");
        if (w.runCommand() != null) {
            sb.append("\n运行命令：\n\n```bash\n").append(w.runCommand()).append("\n```\n");
        }
        if (w.prepareCommand() != null) {
            sb.append("\n造数命令：\n\n```bash\n").append(w.prepareCommand()).append("\n```\n");
        }

        sb.append("\n### 性能指纹（六项必需）\n\n");
        Report.WorkloadFingerprint f = w.fingerprint();
        if (f == null) {
            sb.append("指纹采集失败，本轮数字不得视为完整实测。\n");
        } else {
            sb.append("| 字段 | 值 |\n|---|---|\n");
            sb.append("| MySQL 版本 | ").append(nullToDash(f.mysqlVersion())).append(" |\n");
            sb.append("| innodb_buffer_pool_size | ").append(f.bufferPoolBytes() == null
                    ? "—" : f.bufferPoolBytes() + " B").append(" |\n");
            sb.append("| innodb_flush_method | ").append(nullToDash(f.flushMethod())).append(" |\n");
            sb.append("| innodb_io_capacity | ").append(f.ioCapacity() == null ? "—" : f.ioCapacity()).append(" |\n");
            sb.append("| 磁盘类型/取证 | ").append(nullToDash(f.disk())).append(" |\n");
            sb.append("| 并发度 concurrency | ").append(f.concurrency()).append(" |\n");
            sb.append("| 完整性 | **").append(f.complete() ? "齐全" : "缺失")
                    .append("**；missing=").append(f.missingFields() == null ? "[]" : f.missingFields())
                    .append(" |\n");
            if (f.diskProbeCommand() != null) {
                sb.append("\n磁盘取证命令：`").append(f.diskProbeCommand().replace("`", "'")).append("`\n");
            }
        }

        sb.append("\n### DDL 窗口与关键指标\n\n");
        sb.append("| 项 | 值 |\n|---|---|\n");
        sb.append("| DDL 窗口 offset | ").append(w.ddlStartOffsetMs()).append(" → ")
                .append(w.ddlEndOffsetMs()).append(" ms；客户端等待 ")
                .append(w.ddlWaitedClientMs() == null ? "—" : w.ddlWaitedClientMs() + " ms").append(" |\n");
        sb.append("| 是否获锁并执行 | **").append(Boolean.TRUE.equals(w.lockAcquired()) ? "是" : "否")
                .append("**；lock_wait_timeout 上限 ").append(w.ddlLockWaitTimeoutCapS()).append(" s |\n");
        sb.append("| errno / SQLSTATE | ").append(w.ddlErrno() == null ? "—" : w.ddlErrno())
                .append(" / ").append(nullToDash(w.ddlSqlstate())).append(" |\n");
        if (w.ddlMessageRaw() != null && !w.ddlMessageRaw().isBlank()) {
            sb.append("| 错误原文 | `").append(w.ddlMessageRaw().replace("`", "'")).append("` |\n");
        }
        sb.append("| baselineQps（DDL 前中位数，服务端 Com_* 差分） | ").append(num(w.baselineQps())).append(" |\n");
        sb.append("| troughQps（窗口谷底，服务端 Com_* 差分） | ").append(num(w.troughQps())).append(" |\n");
        sb.append("| dropPct | ").append(w.dropPct() == null ? "—" : num(w.dropPct()) + "%").append(" |\n");
        sb.append("| recovered / recoverySeconds | ").append(w.recovered())
                .append(" / ").append(w.recoverySeconds() == null ? "—" : num(w.recoverySeconds()) + " s").append(" |\n");
        sb.append("| P99 延迟 前/窗口峰值/后（sysbench 秒级） | ").append(num(w.p99BeforeMs()))
                .append(" / ").append(num(w.p99DuringMaxMs())).append(" / ")
                .append(num(w.p99AfterMs())).append(" ms |\n");
        sb.append("| 全程 P95 / P99（sysbench 末段，P95 可能为直方图近似） | ")
                .append(num(w.p95WholeRunMs())).append(" / ").append(num(w.p99WholeRunMs())).append(" ms |\n");
        sb.append("| 峰值 连接/运行线程/MDL PENDING/锁等待 | ").append(w.peakConnections())
                .append(" / ").append(w.peakThreadsRunning()).append(" / ")
                .append(w.peakMdlPending()).append(" / ").append(w.peakLockWaits()).append(" |\n");

        if (w.series() != null && !w.series().isEmpty()) {
            sb.append("\n### 服务端秒级时序（SHOW GLOBAL STATUS 差分；DDL 窗口行加粗）\n\n");
            sb.append("| offsetMs | QPS | TPS | conn | running | MDL pending | lock waits |\n");
            sb.append("|---|---|---|---|---|---|---|\n");
            for (Report.WorkloadPoint p : w.series()) {
                boolean inDdl = p.offsetMs() >= w.ddlStartOffsetMs() && p.offsetMs() <= w.ddlEndOffsetMs();
                String prefix = inDdl ? "**" : "";
                String suffix = inDdl ? "**" : "";
                sb.append("| ").append(prefix).append(p.offsetMs()).append(suffix)
                        .append(" | ").append(prefix).append(num(p.qps())).append(suffix)
                        .append(" | ").append(prefix).append(num(p.tps())).append(suffix)
                        .append(" | ").append(p.threadsConnected() == null ? "—" : prefix + p.threadsConnected() + suffix)
                        .append(" | ").append(p.threadsRunning() == null ? "—" : prefix + p.threadsRunning() + suffix)
                        .append(" | ").append(p.mdlPending() == null ? "—" : prefix + p.mdlPending() + suffix)
                        .append(" | ").append(p.lockWaits() == null ? "—" : prefix + p.lockWaits() + suffix)
                        .append(" |\n");
            }
        }

        if (w.sysbenchIntervals() != null && !w.sysbenchIntervals().isEmpty()) {
            sb.append("\n### sysbench 客户端 interval（P99）\n\n");
            sb.append("| s | tps | qps | P99 ms | err/s |\n|---|---|---|---|---|\n");
            for (Report.SysbenchInterval i : w.sysbenchIntervals()) {
                sb.append("| ").append(i.second()).append(" | ").append(num(i.tps()))
                        .append(" | ").append(num(i.qps())).append(" | ")
                        .append(num(i.latencyP99Ms())).append(" | ")
                        .append(num(i.errorsPerSec())).append(" |\n");
            }
        }

        if (w.caveats() != null && !w.caveats().isEmpty()) {
            sb.append("\n### 口径与注意事项\n\n");
            for (String c : w.caveats()) {
                sb.append("- ").append(c).append("\n");
            }
        }

        if (w.sysbenchRawLog() != null && !w.sysbenchRawLog().isBlank()) {
            sb.append("\n<details><summary>sysbench 原始输出</summary>\n\n```text\n")
                    .append(w.sysbenchRawLog().replace("```", "'''"))
                    .append("\n```\n\n</details>\n");
        }
        sb.append("\n");
    }

    private static String num(java.math.BigDecimal v) {
        return v == null ? "—" : v.stripTrailingZeros().toPlainString();
    }

    /**
     * 行内 SQL 展示：SQL 自带的反引号标识符引号会提前闭合 Markdown 单行 code span
     * （例如 `SELECT * FROM `exp3`.`orders``）。Markdown 仅用于人类阅读，这里去掉内部反引号；
     * 带反引号的权威 SQL 原文仍完整保留在报告 JSON 与 statement_run 中。
     */
    private static String inlineSql(String sql) {
        if (sql == null || sql.isBlank()) {
            return "-";
        }
        return "`" + sql.replace("`", "").trim() + "`";
    }

    private static String nullToDash(String s) {
        return s == null || s.isEmpty() ? "—" : s;
    }

    /**
     * VS-9 测量时刻与可比性标注。新报告读 measurementContext；
     * VS-9 之前的历史 JSON 该字段为 null，走诚实兜底：时间戳按原始字面值展示并注明未记录时区，
     * 批次标识退化为自身 runCode，仍明确给出「不与其他时段/批次比较」的声明。
     */
    private void appendMeasurementContext(StringBuilder sb, Report r) {
        sb.append("## 测量时刻与可比性\n\n");
        Report.MeasurementContext mc = r.measurementContext();
        if (mc != null) {
            sb.append("- 测量时刻：**").append(nullToDash(mc.measuredAt())).append("**");
            if (mc.zoneId() != null && !mc.zoneId().isBlank()) {
                sb.append("（时区 ").append(mc.zoneId()).append("）");
            }
            sb.append("\n");
            sb.append("- 批次标识：**").append(nullToDash(mc.batchId())).append("**");
            if (mc.parentRunCode() != null && !mc.parentRunCode().isBlank()) {
                sb.append("（父 runCode：").append(mc.parentRunCode());
                if (mc.repeatIndex() != null) {
                    sb.append("；本报告为第 ").append(mc.repeatIndex());
                    if (mc.repeatCount() != null) {
                        sb.append("/").append(mc.repeatCount());
                    }
                    sb.append(" 轮子 run：").append(r.runCode());
                }
                sb.append("）");
            } else if (mc.repeatCount() != null && mc.repeatCount() > 1) {
                sb.append("（重复测量父报告，共 ").append(mc.repeatCount()).append(" 轮）");
            } else {
                sb.append("（单次运行，批次即其自身 runCode）");
            }
            sb.append("\n\n");
            sb.append("> ").append(mc.notice() == null
                    ? Report.MeasurementContext.SINGLE_NOTICE : mc.notice()).append("\n\n");
            return;
        }
        // 历史报告（VS-9 之前落盘）：不伪造时区与批次关系
        sb.append("- 测量时刻：**").append(nullToDash(r.createdAt()))
                .append("**（旧版报告未在该字段记录 UTC 偏移，按报告原始字面值展示）\n");
        sb.append("- 批次标识：**").append(r.runCode())
                .append("**（历史单次运行，无重复批次信息）\n\n");
        sb.append("> ").append(Report.MeasurementContext.SINGLE_NOTICE).append("\n\n");
    }

    /**
     * VS-8 重复测量节：先逐轮列出真实原始观测，再给汇总统计；
     * 两个小标题明确区分「单次实测」与「计算统计量」，n&lt;3 不输出离散度结论。
     * VS-9：节首输出批次标识、批次起止时刻（含时区）与「仅批次内可比」声明。
     */
    private void appendRepeatMeasurement(StringBuilder sb, Report.RepeatMeasurement rm) {
        if (rm == null) {
            return;
        }
        sb.append("## 重复测量（独立克隆 ×").append(rm.requestedRepeats()).append("）\n\n");
        sb.append("> ").append(rm.statisticBasis()).append("\n\n");
        // VS-9：批次身份与测量时刻（含时区），把三次重复锚定为同一批次内的连续测量
        sb.append("- 批次标识（父 runCode）：**").append(nullToDash(rm.batchId())).append("**\n");
        sb.append("- 批次测量窗口：").append(nullToDash(rm.batchStartedAt()))
                .append(" → ").append(nullToDash(rm.batchFinishedAt()));
        if (rm.zoneId() != null && !rm.zoneId().isBlank()) {
            sb.append("（时区 ").append(rm.zoneId()).append("）");
        }
        sb.append("\n");
        if (rm.comparabilityNotice() != null && !rm.comparabilityNotice().isBlank()) {
            sb.append("- 可比性声明：").append(rm.comparabilityNotice()).append("\n");
        }
        sb.append("- 请求轮数：**").append(rm.requestedRepeats())
                .append("**；完成轮数：").append(rm.completedRepeats())
                .append("；有效样本 n=**").append(rm.sampleCount()).append("**\n");
        sb.append("- 跨轮指纹可比性：**").append(rm.comparabilityStatus()).append("**");
        if (RepeatAggregator.INCOMPARABLE.equals(rm.comparabilityStatus())) {
            sb.append("（版本/参数发生漂移；下列各轮原始值仍完整保留，但不做汇总合并）");
        }
        sb.append("\n");
        if (rm.incomparableReasons() != null) {
            for (String reason : rm.incomparableReasons()) {
                sb.append("  - ").append(reason).append("\n");
            }
        }
        sb.append("\n");

        sb.append("### 各轮原始观测（单次实测，非汇总值）\n\n");
        sb.append("| 轮 | runCode | 状态 | 测量时刻 | 跌幅% | 基线 QPS | 谷底 QPS | 恢复 s | DDL 等待 ms | MDL 峰值 |\n");
        sb.append("|---|---|---|---|---|---|---|---|---|---|\n");
        for (Report.RepeatAttempt a : rm.attempts()) {
            java.util.Map<String, java.math.BigDecimal> m = a.metrics();
            sb.append("| ").append(a.index())
                    .append(" | ").append(nullToDash(a.runCode()))
                    .append(" | ").append(nullToDash(a.status()))
                    .append(" | ").append(nullToDash(a.measuredAt()))
                    .append(" | ").append(metric(m, RepeatAggregator.DROP_PCT))
                    .append(" | ").append(metric(m, RepeatAggregator.BASELINE_QPS))
                    .append(" | ").append(metric(m, RepeatAggregator.TROUGH_QPS))
                    .append(" | ").append(metric(m, RepeatAggregator.RECOVERY_SECONDS))
                    .append(" | ").append(metric(m, RepeatAggregator.DDL_WAITED_MS))
                    .append(" | ").append(metric(m, RepeatAggregator.PEAK_MDL_PENDING))
                    .append(" |\n");
        }
        sb.append("\n");

        sb.append("### 汇总统计（由各轮真实观测计算，非任何一次实测）\n\n");
        if (rm.stats() == null || rm.stats().isEmpty()) {
            sb.append("无可汇总统计：没有成功轮次，或跨轮指纹不可比（见上）。\n\n");
            return;
        }
        sb.append("| 指标 | n | 中位数 | 区间 min–max | 极差 | 样本标准差 | 离散度判定 |\n");
        sb.append("|---|---|---|---|---|---|---|\n");
        for (java.util.Map.Entry<String, Report.MetricStat> e : rm.stats().entrySet()) {
            Report.MetricStat s = e.getValue();
            String label = RepeatAggregator.METRIC_LABELS.getOrDefault(e.getKey(), e.getKey());
            String interval = s.dispersionAssessed()
                    ? num(s.min()) + " – " + num(s.max())
                    : num(s.min()) + " – " + num(s.max()) + "（n<3，仅供参考）";
            String dispersion = s.dispersionAssessed() ? "已评估（n≥3）" : "样本不足，不下离散度结论";
            sb.append("| ").append(label)
                    .append(" | ").append(s.n())
                    .append(" | ").append(num(s.median()))
                    .append(" | ").append(interval)
                    .append(" | ").append(s.range() == null ? "—" : num(s.range()))
                    .append(" | ").append(s.sampleStddev() == null ? "—" : num(s.sampleStddev()))
                    .append(" | ").append(dispersion)
                    .append(" |\n");
        }
        sb.append("\n");
        for (Report.MetricStat s : rm.stats().values()) {
            if (s.note() != null && !s.note().isBlank()) {
                sb.append("- ⚠️ ").append(s.note()).append("\n");
            }
        }
        sb.append("\n");
    }

    private static String metric(java.util.Map<String, java.math.BigDecimal> metrics, String key) {
        java.math.BigDecimal v = metrics == null ? null : metrics.get(key);
        return v == null ? "—" : num(v);
    }
}
