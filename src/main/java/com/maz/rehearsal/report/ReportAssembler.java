package com.maz.rehearsal.report;

import com.maz.rehearsal.clone.CloneHandle;
import com.maz.rehearsal.common.model.ParseIssue;
import com.maz.rehearsal.common.model.StatementDraft;
import com.maz.rehearsal.exec.ProbeLadderResult;
import com.maz.rehearsal.exec.ProbeResult;
import com.maz.rehearsal.exec.StatementJudgement;
import com.maz.rehearsal.orchestrator.StatementExecution;
import org.springframework.stereotype.Component;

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
            int lockWaitTimeoutS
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
        Report.Environment environment = new Report.Environment(
                ctx.mysqlVersion(), ctx.versionComment(), ctx.bufferPoolBytes(), ctx.flushMethod(),
                ctx.ioCapacity(), ctx.changeBuffering(), ctx.disk(), "LOGICAL",
                fingerprintComplete, missing);

        // ---- 克隆段 ----
        Report.CloneSection cloneSection = null;
        if (ctx.cloneHandle() != null && ctx.cloneHandle().stats() != null) {
            var st = ctx.cloneHandle().stats();
            long cloneDuration = ctx.cloneHandle().startContainerMs() + ctx.cloneHandle().logicalCloneMs()
                    + ctx.cloneHandle().verifyMs();
            cloneSection = new Report.CloneSection("FULL", st.rowsCloned(), st.dataBytes(),
                    st.indexBytes(), ratio, cloneDuration,
                    new Report.Verify(st.countMatch(), st.checksumMatch()),
                    ctx.cloneHandle().startContainerMs(), ctx.cloneHandle().logicalCloneMs(), ctx.cloneHandle().verifyMs());
        }

        // ---- 四套状态之 2/3：结论级别 + 整份可用性 ----
        String conclusionLevel = "SUCCEEDED".equals(ctx.runStatus()) && fingerprintComplete
                && cloneSection != null ? "MEASURED" : "NONE";
        String verdictStatus = computeVerdict(ctx.runStatus(), ctx.execs());

        // ---- 语句卡 ----
        List<Report.StatementReport> statements = new ArrayList<>();
        for (StatementExecution ex : ctx.execs()) {
            statements.add(toStatementReport(ex, draftBySeq.get(ex.row().seq()),
                    ctx.lockWaitTimeoutS(), ctx.sqlMode()));
        }

        // ---- 指纹（排除时间戳/容器/端口/runCode） ----
        List<String> hashes = ctx.execs().stream().map(e -> e.row().stmtHash()).toList();
        String fp = fingerprintService.sha256(hashes, ctx.mysqlVersion(), ctx.sqlMode(), ctx.seed(),
                "LOGICAL", ctx.baselineHash(), ctx.bufferPoolBytes(), ctx.flushMethod(),
                ctx.ioCapacity(), ctx.changeBuffering());
        Report.Fingerprint fingerprint = new Report.Fingerprint(fp,
                fingerprintService.reproduceCommand(ctx.runCode(), ctx.seed()));

        Report draft = new Report(
                "0.1", ctx.runCode(), ctx.runStatus(), conclusionLevel, verdictStatus,
                ctx.createdAtIso(),
                new Report.ChangeSetSection(ctx.sourceType(), ctx.sourceRef(), ctx.targetRef(),
                        total, ctx.declaredHash(), ctx.baselineHash(), ctx.sqlMode(), ctx.seed()),
                environment, cloneSection,
                new Report.Drift(ctx.drift(), ctx.driftNote()),
                new Report.Load("NONE", null, null),
                batch, statements, List.of(), fingerprint, null, ctx.stageTrack());

        String markdown = markdownRenderer.render(draft);
        return new Report(draft.schemaVersion(), draft.runCode(), draft.status(),
                draft.conclusionLevel(), draft.verdictStatus(), draft.createdAt(), draft.changeSet(),
                draft.environment(), draft.cloneSection(), draft.drift(), draft.load(), draft.batch(),
                draft.statements(), draft.timeline(), draft.fingerprint(), markdown, draft.stageTrack());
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
                                                     int lockWaitTimeoutS, String sqlMode) {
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

        Report.Execution execution;
        if (ex.outcome() != null) {
            var o = ex.outcome();
            execution = new Report.Execution(ex.status(), o.elapsedClientMs(), o.errno(),
                    o.sqlState(), o.messageRaw(), lockWaitTimeoutS);
        } else {
            execution = new Report.Execution("SKIPPED", null, null, null, null, lockWaitTimeoutS);
        }

        Report.Reconstruction reconstruction = toReconstruction(ex);

        // VS-1 不采集锁/MDL/QPS：全部 null，禁止写 0 冒充实测（规格 §4 / AGENTS 纪律 2）
        Report.Lock lock = new Report.Lock(null, null, null);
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
