package com.maz.rehearsal.report;

import com.maz.rehearsal.clone.CloneHandle;
import com.maz.rehearsal.common.model.ParseIssue;
import com.maz.rehearsal.common.model.StatementDraft;
import com.maz.rehearsal.exec.ProbeLadderResult;
import com.maz.rehearsal.exec.ProbeResult;
import com.maz.rehearsal.exec.StatementJudgement;
import com.maz.rehearsal.lock.LongTransactionPrecheck;
import com.maz.rehearsal.lock.MdlEvidence;
import com.maz.rehearsal.orchestrator.StatementExecution;
import com.maz.rehearsal.workload.DbMetricsSampler;
import com.maz.rehearsal.workload.ImpactAnalyzer;
import com.maz.rehearsal.workload.SysbenchOutputParser;
import com.maz.rehearsal.workload.WorkloadEvidence;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 把编排期运行证据装配成规格 §4 的不可变 Report。
 * 任何缺失证据一律 null/UNKNOWN + reasons，禁止补零或补 NO。
 */
@Component
public class ReportAssembler {

    private final ReversibilityClassifier reversibilityClassifier;
    private final FingerprintService fingerprintService;
    private final MarkdownRenderer markdownRenderer;

    public ReportAssembler(ReversibilityClassifier reversibilityClassifier,
                           FingerprintService fingerprintService,
                           MarkdownRenderer markdownRenderer) {
        this.reversibilityClassifier = reversibilityClassifier;
        this.fingerprintService = fingerprintService;
        this.markdownRenderer = markdownRenderer;
    }

    /** 装配输入（由 orchestrator 填充；clone 为 null 表示未走到克隆）。 */
    public record AssemblyContext(
            String runCode,
            String runStatus,
            String createdAtIso,
            String sourceType,
            String sourceRef,
            String targetRef,
            String declaredHash,
            String baselineHash,
            String sqlMode,
            long seed,
            String mysqlVersion,
            String versionComment,
            long bufferPoolBytes,
            String flushMethod,
            Integer ioCapacity,
            String changeBuffering,
            String disk,
            CloneHandle cloneHandle,
            boolean drift,
            String driftNote,
            List<StatementExecution> execs,
            List<Report.StageTrackPoint> stageTrack,
            List<StatementDraft> drafts,
            int lockWaitTimeoutS,
            // VS-2：执行前长事务预检快照（可为 null=未执行到预检）与 MDL 场景证据（非场景为 null）
            LongTransactionPrecheck.Snapshot precheckSnapshot,
            MdlEvidence mdlEvidence,
            // VS-3：QPS_IMPACT 场景证据（非该场景为 null）
            WorkloadEvidence workloadEvidence,
            // VS-9：批次归属。parentRunCode 非空表示本报告是 repeat>1 批次的子轮；
            // repeatIndex 从 1 开始；repeatCount 为请求轮数（单次运行为 1）
            String parentRunCode,
            Integer repeatIndex,
            int repeatCount
    ) {}

    public Report assemble(AssemblyContext ctx) {
        Map<Integer, StatementDraft> draftBySeq = ctx.drafts() == null ? Map.of()
                : ctx.drafts().stream().collect(Collectors.toMap(StatementDraft::seq, Function.identity(), (a, b) -> a));

        // ---- 批次计数（首败即停语义） ----
        int total = ctx.execs().size();
        int applied = (int) ctx.execs().stream().filter(e -> "APPLIED".equals(e.status())).count();
        int skipped = (int) ctx.execs().stream().filter(e -> "SKIPPED".equals(e.status())).count();
        Integer failedSeq = ctx.execs().stream()
                .filter(e -> "FAILED".equals(e.status()))
                .map(e -> e.row().seq()).findFirst().orElse(null);
        boolean halfApplied = failedSeq != null && applied > 0;
        // AC-1 逐字文案（规格 §5.2 402 行，无尾句号）；与 §4 示例 288 行的冲突以 AC 为准（见 README 冲突记录）
        String warning = failedSeq == null ? null
                : "第 " + failedSeq + " 条失败，前 " + applied
                + " 条已生效；生产同序执行将留下半成品，DDL 隐式提交、无法整体回滚";
        Report.Batch batch = new Report.Batch(true, total, applied, failedSeq, skipped, halfApplied, warning);

        // ---- 环境指纹完整性（缺项不得 MEASURED） ----
        List<String> missing = new ArrayList<>();
        if (isBlank(ctx.mysqlVersion())) missing.add("mysqlVersion");
        if (ctx.bufferPoolBytes() <= 0) missing.add("bufferPoolBytes");
        if (isBlank(ctx.flushMethod())) missing.add("flushMethod");
        if (ctx.ioCapacity() == null) missing.add("ioCapacity");
        if (isBlank(ctx.changeBuffering())) missing.add("changeBuffering");
        if (isBlank(ctx.disk())) missing.add("disk");
        Double ratio = null;
        if (ctx.cloneHandle() != null && ctx.cloneHandle().stats() != null && ctx.bufferPoolBytes() > 0) {
            long used = ctx.cloneHandle().stats().dataBytes() + ctx.cloneHandle().stats().indexBytes();
            ratio = (double) used / ctx.bufferPoolBytes();
        }
        if (ratio == null) missing.add("tableToPoolRatio");
        boolean fingerprintComplete = missing.isEmpty();
        // 克隆方式取实际落地路径（降级后可能与请求路径不同）；无句柄（未走到克隆）为 UNKNOWN，不写死 LOGICAL
        String effectiveCloneMethod = ctx.cloneHandle() == null
                ? "UNKNOWN" : ctx.cloneHandle().actualMethod();
        Report.Environment environment = new Report.Environment(
                ctx.mysqlVersion(), ctx.versionComment(), ctx.bufferPoolBytes(), ctx.flushMethod(),
                ctx.ioCapacity(), ctx.changeBuffering(), ctx.disk(), effectiveCloneMethod,
                fingerprintComplete, missing);

        // ---- 克隆段 ----
        Report.CloneSection cloneSection = null;
        if (ctx.cloneHandle() != null && ctx.cloneHandle().stats() != null) {
            var ch = ctx.cloneHandle();
            var st = ch.stats();
            long physicalMs = ch.physicalCloneMs() == null ? 0L : ch.physicalCloneMs();
            long prepareMs = ch.datadirPrepareMs() == null ? 0L : ch.datadirPrepareMs();
            long cloneDuration = ch.startContainerMs() + ch.logicalCloneMs() + ch.verifyMs()
                    + physicalMs + prepareMs;
            cloneSection = new Report.CloneSection("FULL", st.rowsCloned(), st.dataBytes(),
                    st.indexBytes(), ratio, cloneDuration,
                    new Report.Verify(st.countMatch(), st.checksumMatch()),
                    ch.startContainerMs(), ch.logicalCloneMs(), ch.verifyMs(),
                    ch.requestedMethod(), ch.actualMethod(), ch.fallbackReason(),
                    ch.physicalCloneMs(), ch.physicalCloneBytes(), ch.datadirPrepareMs());
        }

        // ---- 四套状态之 2/3：结论级别 + 整份可用性 ----
        String conclusionLevel = "SUCCEEDED".equals(ctx.runStatus()) && fingerprintComplete
                && cloneSection != null ? "MEASURED" : "NONE";
        String verdictStatus = computeVerdict(ctx.runStatus(), ctx.execs());

        // ---- 语句卡 ----
        List<Report.StatementReport> statements = new ArrayList<>();
        for (StatementExecution ex : ctx.execs()) {
            statements.add(toStatementReport(ex, draftBySeq.get(ex.row().seq()),
                    ctx.lockWaitTimeoutS(), ctx.sqlMode(), ctx.mdlEvidence(), ctx.workloadEvidence()));
        }

        // ---- 指纹（排除时间戳/容器/端口/runCode；克隆方式为真实环境因子） ----
        List<String> hashes = ctx.execs().stream().map(e -> e.row().stmtHash()).toList();
        String fp = fingerprintService.sha256(hashes, ctx.mysqlVersion(), ctx.sqlMode(), ctx.seed(),
                effectiveCloneMethod, ctx.baselineHash(), ctx.bufferPoolBytes(), ctx.flushMethod(),
                ctx.ioCapacity(), ctx.changeBuffering());
        Report.Fingerprint fingerprint = new Report.Fingerprint(fp,
                fingerprintService.reproduceCommand(ctx.runCode(), ctx.seed()));

        Report.LongTrxPrecheck precheckView = toReportPrecheck(ctx.precheckSnapshot());
        Report.MdlScenario mdlView = toMdlScenario(ctx.mdlEvidence());
        Report.WorkloadImpact workloadView = toWorkloadImpact(ctx.workloadEvidence());
        Report.MeasurementContext measurementContext = measurementContext(ctx);

        Report draft = new Report(
                "0.1", ctx.runCode(), ctx.runStatus(), conclusionLevel, verdictStatus,
                ctx.createdAtIso(),
                new Report.ChangeSetSection(ctx.sourceType(), ctx.sourceRef(), ctx.targetRef(),
                        total, ctx.declaredHash(), ctx.baselineHash(), ctx.sqlMode(), ctx.seed()),
                environment, cloneSection,
                new Report.Drift(ctx.drift(), ctx.driftNote()),
                new Report.Load("NONE", null, null),
                batch, statements, List.of(), fingerprint, null, ctx.stageTrack(),
                precheckView, mdlView, workloadView, null, measurementContext);

        String markdown = markdownRenderer.render(draft);
        return new Report(draft.schemaVersion(), draft.runCode(), draft.status(),
                draft.conclusionLevel(), draft.verdictStatus(), draft.createdAt(), draft.changeSet(),
                draft.environment(), draft.cloneSection(), draft.drift(), draft.load(), draft.batch(),
                draft.statements(), draft.timeline(), draft.fingerprint(), markdown, draft.stageTrack(),
                draft.longTransactionPrecheck(), draft.mdlScenario(), draft.workloadImpact(), null,
                measurementContext);
    }

    /**
     * VS-9：构造可比性标注。子轮（parentRunCode 非空）批次标识=父 runCode 并带轮次；
     * 单次运行以自身 runCode 作为单轮批次，使用单次声明。
     */
    private Report.MeasurementContext measurementContext(AssemblyContext ctx) {
        boolean child = ctx.parentRunCode() != null && !ctx.parentRunCode().isBlank();
        int count = Math.max(1, ctx.repeatCount());
        if (child) {
            return new Report.MeasurementContext(
                    Report.MeasurementContext.nowIso(),
                    Report.MeasurementContext.systemZoneId(),
                    ctx.parentRunCode(), ctx.parentRunCode(),
                    ctx.repeatIndex(), count,
                    Report.MeasurementContext.BATCH_NOTICE);
        }
        return new Report.MeasurementContext(
                Report.MeasurementContext.nowIso(),
                Report.MeasurementContext.systemZoneId(),
                ctx.runCode(), null, null, 1,
                Report.MeasurementContext.SINGLE_NOTICE);
    }

    /**
     * VS-8：把代表轮（第 1 个成功子 run）的完整报告改挂到父 runCode，并附加重复测量汇总块。
     *
     * <p>除 runCode、复现命令、markdown 与新增的 repeatMeasurement 外，其余字段全部保持代表轮原样——
     * 父报告正文就是一次真实单次观测，汇总统计只存在于独立的 repeatMeasurement 块，
     * 不把中位数/均值拼进任何实测字段。
     */
    public Report attachRepeatMeasurement(Report representative, String parentCode,
                                          Report.RepeatMeasurement measurement) {
        long seed = representative.changeSet() == null ? 0L : representative.changeSet().seed();
        Report.Fingerprint fp = representative.fingerprint() == null ? null
                : new Report.Fingerprint(representative.fingerprint().sha256(),
                        fingerprintService.reproduceCommand(parentCode, seed));
        // VS-9：父报告是批次汇总视图，其可比性标注是批次级（无轮次序号，批次标识=父 runCode），
        // 不复用代表轮子报告的标注。
        Report.MeasurementContext parentContext = new Report.MeasurementContext(
                Report.MeasurementContext.nowIso(),
                Report.MeasurementContext.systemZoneId(),
                parentCode, null, null, measurement.requestedRepeats(),
                Report.MeasurementContext.BATCH_NOTICE);
        Report draft = new Report(
                representative.schemaVersion(), parentCode, representative.status(),
                representative.conclusionLevel(), representative.verdictStatus(),
                representative.createdAt(), representative.changeSet(),
                representative.environment(), representative.cloneSection(),
                representative.drift(), representative.load(), representative.batch(),
                representative.statements(), representative.timeline(), fp, null,
                representative.stageTrack(), representative.longTransactionPrecheck(),
                representative.mdlScenario(), representative.workloadImpact(), measurement,
                parentContext);
        String markdown = markdownRenderer.render(draft);
        return new Report(draft.schemaVersion(), draft.runCode(), draft.status(),
                draft.conclusionLevel(), draft.verdictStatus(), draft.createdAt(), draft.changeSet(),
                draft.environment(), draft.cloneSection(), draft.drift(), draft.load(), draft.batch(),
                draft.statements(), draft.timeline(), fp, markdown, draft.stageTrack(),
                draft.longTransactionPrecheck(), draft.mdlScenario(), draft.workloadImpact(),
                measurement, parentContext);
    }

    /** lock 包预检快照 → 报告契约；null（未走到预检）保持 null，不补 CLEAN 冒充测量。 */
    private Report.LongTrxPrecheck toReportPrecheck(LongTransactionPrecheck.Snapshot s) {
        if (s == null) {
            return null;
        }
        List<Report.LongTrxView> views = s.transactions().stream()
                .map(r -> new Report.LongTrxView(r.trxId(), r.mysqlThreadId(), r.ageSeconds(),
                        r.state(), r.query(), r.rowsLocked(), r.rowsModified()))
                .toList();
        return new Report.LongTrxPrecheck(s.status(), s.thresholdSeconds(), s.hit(),
                s.ddlBlocked(), s.scenarioInduced(), s.warning(), views);
    }

    /** lock 包 MDL 证据 → 报告契约；非 MDL 场景为 null。 */
    private Report.MdlScenario toMdlScenario(MdlEvidence e) {
        if (e == null) {
            return null;
        }
        List<Report.MdlSample> samples = e.samples().stream()
                .map(s -> new Report.MdlSample(s.tOffsetMs(), s.pending(), s.granted(),
                        s.waitingThreadIds()))
                .toList();
        return new Report.MdlScenario("MDL_LOCK_WAIT", e.targetSeq(), e.targetSchema(),
                e.targetTable(), e.lockWaitTimeoutS(),
                new Report.MdlHolder(e.holderThreadId(), e.holdSql(), e.trxAgeSecondsAtDdl()),
                new Report.MdlDdlWait(e.errno(), e.sqlState(), e.messageRaw(), e.waitedClientMs(),
                        e.lockWaitTimeout(), e.lockWaitTimeoutS()),
                new Report.MdlProbe(e.probeSql(), e.probeCompleted(), e.probeObservedMs(),
                        e.probeOutcome()),
                e.peakPendingMdl(), samples, e.conclusion());
    }

    /** VS-3 workload 包证据 → 报告契约；非 QPS_IMPACT 场景为 null。 */
    private Report.WorkloadImpact toWorkloadImpact(WorkloadEvidence e) {
        if (e == null) {
            return null;
        }
        var o = e.options();
        var s = e.summary();
        var fp = e.fingerprint();
        var ddl = e.ddlOutcome();

        List<Report.WorkloadPoint> series = new ArrayList<>();
        for (DbMetricsSampler.Point p : e.points()) {
            series.add(new Report.WorkloadPoint(p.offsetMs(),
                    bd(p.qps()), bd(p.tps()), p.threadsConnected(), p.threadsRunning(),
                    p.mdlPending(), p.lockWaits(), p.complete()));
        }
        List<Report.SysbenchInterval> intervals = new ArrayList<>();
        if (e.sysbench() != null) {
            for (SysbenchOutputParser.IntervalPoint ip : e.sysbench().intervals()) {
                intervals.add(new Report.SysbenchInterval(ip.second(), ip.threads(),
                        bd(ip.tps()), bd(ip.qps()), bd(ip.latencyPctMs()), bd(ip.errorsPerSec())));
            }
        }
        Report.WorkloadFingerprint fingerprint = fp == null ? null
                : new Report.WorkloadFingerprint(fp.mysqlVersion(), fp.bufferPoolBytes(),
                        fp.flushMethod(), fp.ioCapacity(), fp.disk(), fp.diskProbeCommand(),
                        fp.concurrency(), fp.complete(), fp.missingFields());

        return new Report.WorkloadImpact(
                o.source(), o.image(),
                e.sysbench() == null ? null : e.sysbench().version(),
                o.script(), o.threads(), o.durationS(), o.warmupS(), o.reportIntervalS(),
                o.tables(), o.tableSize(), o.seed(),
                e.preparation() == null ? null : e.preparation().runCommand(),
                e.preparation() == null ? null : e.preparation().prepareCommand(),
                fingerprint,
                e.targetSchema(), e.targetTable(), e.targetSeq(),
                e.sysbenchStartOffsetMs(), e.ddlStartOffsetMs(), e.ddlEndOffsetMs(),
                ddl == null ? null : ddl.elapsedClientMs(),
                e.lockAcquired(), o.ddlLockWaitTimeoutS(),
                ddl == null ? null : ddl.errno(),
                ddl == null ? null : ddl.sqlState(),
                ddl == null ? null : ddl.messageRaw(),
                s == null ? null : bd(s.baselineQps()),
                s == null ? null : bd(s.troughQps()),
                s == null ? null : bd(s.dropPct()),
                s == null ? null : bd(s.recoverySeconds()),
                s == null ? null : s.recovered(),
                s == null ? null : s.recoveryCriterion(),
                s == null ? null : bd(s.p99BeforeMs()),
                s == null ? null : bd(s.p99DuringMaxMs()),
                s == null ? null : bd(s.p99AfterMs()),
                e.sysbench() == null ? null : bd(e.sysbench().latencyP95Ms()),
                e.sysbench() == null ? null : bd(e.sysbench().latencyP99Ms()),
                s == null ? null : s.peakConnections(),
                s == null ? null : s.peakThreadsRunning(),
                s == null ? null : s.peakMdlPending(),
                s == null ? null : s.peakLockWaits(),
                List.copyOf(series), List.copyOf(intervals),
                e.sysbenchRawLog(), e.prepareLog(),
                s == null ? null : s.conclusion(),
                s == null ? "NONE" : s.conclusionLevel(),
                e.caveats() == null ? List.of() : List.copyOf(e.caveats()));
    }

    private static BigDecimal bd(Double v) {
        return v == null ? null : BigDecimal.valueOf(v);
    }

    private String computeVerdict(String runStatus, List<StatementExecution> execs) {
        if ("FAILED".equals(runStatus) || "TIMEOUT".equals(runStatus)) {
            return "UNAVAILABLE";
        }
        // 已成功执行的语句若 rebuilt 不可判 → 整份 PARTIAL；
        // FAILED/SKIPPED 语句携带 UNAVAILABLE 是语义本身（DDL_FAILED / 首败跳过），不算采集缺口。
        boolean partial = execs.stream()
                .filter(e -> "APPLIED".equals(e.status()))
                .anyMatch(e -> {
                    StatementJudgement j = e.judgement();
                    return j == null || "UNKNOWN".equals(j.rebuilt())
                            || !"AVAILABLE".equals(j.judgementStatus());
                });
        return partial ? "PARTIAL" : "AVAILABLE";
    }

    private Report.StatementReport toStatementReport(StatementExecution ex, StatementDraft draft,
                                                     int lockWaitTimeoutS, String sqlMode,
                                                     MdlEvidence mdlEvidence,
                                                     WorkloadEvidence workloadEvidence) {
        var row = ex.row();
        String schema = row.objectSchema() != null ? row.objectSchema() : null;
        Report.Obj object = new Report.Obj(schema, row.objectName());

        List<Report.ParseIssueView> issueViews = new ArrayList<>();
        String parser = "REGEX";
        if (draft != null) {
            parser = draft.parseStatus() == com.maz.rehearsal.common.model.ParseStatus.FALLBACK
                    ? "REGEX+JSQLPARSER(fallback)" : "REGEX+JSQLPARSER";
            for (ParseIssue i : draft.issues()) {
                issueViews.add(new Report.ParseIssueView(i.code(), i.message(), i.line()));
            }
        }
        Report.Parse parse = new Report.Parse(row.parseStatus(), parser, issueViews);

        // MDL / QPS_IMPACT 场景目标语句实际使用场景级 lock_wait_timeout（可能与全局执行配置不同）
        boolean mdlForThis = mdlEvidence != null && mdlEvidence.targetSeq() == row.seq();
        boolean workloadForThis = workloadEvidence != null
                && workloadEvidence.targetSeq() == row.seq();
        int effectiveLockTimeoutS;
        if (mdlForThis) {
            effectiveLockTimeoutS = mdlEvidence.lockWaitTimeoutS();
        } else if (workloadForThis) {
            effectiveLockTimeoutS = workloadEvidence.options().ddlLockWaitTimeoutS();
        } else {
            effectiveLockTimeoutS = lockWaitTimeoutS;
        }

        Report.Execution execution;
        if (ex.outcome() != null) {
            var o = ex.outcome();
            execution = new Report.Execution(ex.status(), o.elapsedClientMs(), o.errno(),
                    o.sqlState(), o.messageRaw(), effectiveLockTimeoutS);
        } else {
            execution = new Report.Execution("SKIPPED", null, null, null, null, effectiveLockTimeoutS);
        }

        Report.Reconstruction reconstruction = toReconstruction(ex);

        // 非 MDL 场景不采集锁/MDL/QPS：全部 null，禁止写 0 冒充实测（规格 §4 / AGENTS 纪律 2）；
        // MDL 目标语句填真实等待耗时、PENDING 峰值与采样曲线引用（samples 在顶层 mdlScenario）
        Report.Lock lock = mdlForThis
                ? new Report.Lock(mdlEvidence.waitedClientMs(), mdlEvidence.peakPendingMdl(),
                        "mdlScenario.samples#seq" + row.seq())
                : new Report.Lock(null, null, null);
        Report.Performance performance = new Report.Performance(null, null, null, null);

        Report.Binlog binlog = new Report.Binlog(ex.binlogDdlBytes(), null,
                ex.binlogBefore() == null ? null : ex.binlogBefore().file() + ":" + ex.binlogBefore().position(),
                ex.binlogAfter() == null ? null : ex.binlogAfter().file() + ":" + ex.binlogAfter().position());

        boolean executed = ex.outcome() != null && "APPLIED".equals(ex.status());
        Report.Reversibility reversibility = reversibilityClassifier.classify(
                row.ddlType(), sqlMode, executed);

        Report.StaticPrecheck precheck = new Report.StaticPrecheck(
                expectedAlgorithm(row.ddlType()), "mvp-0.1",
                matchObserved(row.ddlType(), ex.judgement()));

        return new Report.StatementReport(row.seq(), row.rawSql(), object, row.ddlType(), parse,
                execution, reconstruction, lock, performance, binlog, reversibility, precheck);
    }

    private Report.Reconstruction toReconstruction(StatementExecution ex) {
        StatementJudgement j = ex.judgement();
        Report.TableId tableId = null;
        if (ex.idBefore() != null || ex.idAfter() != null) {
            tableId = new Report.TableId(
                    ex.idBefore() == null ? null : ex.idBefore().serialized(),
                    ex.idAfter() == null ? null : ex.idAfter().serialized(),
                    (ex.idBefore() != null && ex.idBefore().partitioned())
                            || (ex.idAfter() != null && ex.idAfter().partitioned()));
        }

        List<Report.Reason> reasons = new ArrayList<>();
        String rebuilt = "UNKNOWN";
        String algo = "UNKNOWN";
        String judgementStatus = "UNAVAILABLE";
        List<String> stages = ex.stages() == null ? List.of() : ex.stages();
        if (j != null) {
            rebuilt = j.rebuilt();
            algo = j.actualAlgorithm();
            judgementStatus = j.judgementStatus();
            for (String code : j.reasons()) {
                reasons.add(new Report.Reason(code, reasonMessage(code), "statement_run#" + ex.row().seq()));
            }
        } else if ("SKIPPED".equals(ex.status())) {
            reasons.add(new Report.Reason("SKIPPED_FIRST_FAILURE_STOP",
                    "首败即停：前序语句失败，本条未执行，无重建证据", "statement_run#" + ex.row().seq()));
        } else {
            reasons.add(new Report.Reason("EVIDENCE_UNAVAILABLE", "未取得判定证据",
                    "statement_run#" + ex.row().seq()));
        }

        Report.Probe probe = toProbe(ex.probes());
        return new Report.Reconstruction(rebuilt, algo, judgementStatus, reasons, tableId, stages, probe);
    }

    private Report.Probe toProbe(ProbeLadderResult probes) {
        if (probes == null || !probes.applicable()) {
            return null;
        }
        Report.ProbeLevel instant = null;
        Report.ProbeLevel inplaceNone = null;
        Report.ProbeLevel copy = null;
        for (ProbeResult p : probes.attempts()) {
            Report.ProbeLevel level = new Report.ProbeLevel(p.supported(), p.errno(),
                    p.messageRaw());
            switch (p.level()) {
                case "INSTANT" -> instant = level;
                case "INPLACE_NONE" -> inplaceNone = level;
                case "COPY" -> copy = level;
                default -> { }
            }
        }
        return new Report.Probe(instant, inplaceNone, copy);
    }

    private static String expectedAlgorithm(String ddlType) {
        if (ddlType == null) return null;
        return switch (ddlType) {
            case com.maz.rehearsal.common.model.DdlType.ALTER_ADD_COLUMN -> "INSTANT";
            case com.maz.rehearsal.common.model.DdlType.ALTER_ADD_INDEX -> "INPLACE_NON_REBUILD";
            default -> null;
        };
    }

    private static Boolean matchObserved(String ddlType, StatementJudgement j) {
        String expected = expectedAlgorithm(ddlType);
        if (expected == null || j == null) return null;
        return expected.equals(j.actualAlgorithm());
    }

    private static String reasonMessage(String code) {
        return switch (code) {
            case "DDL_FAILED" -> "语句未成功执行，无重建证据";
            case "SKIPPED_NO_EVIDENCE" -> "语句被跳过，无执行证据";
            case "TABLE_ID_UNAVAILABLE" -> "TABLE_ID 查询失败，无法证明是否重建";
            case "PARTITION_EVIDENCE_MISSING" -> "分区表 TABLE_ID 聚合不完整（含子分区），判定不可用";
            case "STAGE_EVIDENCE_MISSING" -> "未采集到 stage 序列，算法细分不可用";
            case "LOG_APPLY_INDEX_PRESENT" -> "存在 log apply index，按 INPLACE 非重建处理";
            default -> code;
        };
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
