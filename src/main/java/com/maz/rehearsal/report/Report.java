package com.maz.rehearsal.report;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

/**
 * 报告 JSON 契约（规格 §4 字段级）。
 * 四套状态分居不同字段，禁止混用：{@link #status} / {@link #conclusionLevel} /
 * {@link #verdictStatus} / 单条 {@link Reconstruction#rebuilt}。
 * 唯一规格外新增字段是顶层 {@link #stageTrack}：AC-1 要求阶段条每段真实毫秒且刷新一致，
 * §4 示例未列该字段，按「AC 也是规格」补入，已在 README 冲突记录中说明。
 */
public record Report(
        String schemaVersion,
        String runCode,
        String status,
        String conclusionLevel,
        String verdictStatus,
        String createdAt,
        ChangeSetSection changeSet,
        Environment environment,
        @JsonProperty("clone") CloneSection cloneSection,
        Drift drift,
        Load load,
        Batch batch,
        List<StatementReport> statements,
        List<TimelinePoint> timeline,
        Fingerprint fingerprint,
        String markdown,
        List<StageTrackPoint> stageTrack
) {

    public record ChangeSetSection(
            String sourceType, String sourceRef, String targetRef, int statementCount,
            String declaredSchemaHash, String baselineSchemaHash, String sqlMode, long seed) {}

    public record Environment(
            String mysqlVersion, String versionComment, long bufferPoolBytes, String flushMethod,
            Integer ioCapacity, String changeBuffering, String disk, String cloneMethod,
            boolean fingerprintComplete, List<String> missingFields) {}

    public record CloneSection(
            String mode, long rowsCloned, long dataBytes, long indexBytes, Double tableToPoolRatio,
            long durationMs, Verify verify,
            long startContainerMs, long logicalCloneMs, long verifyMs) {}

    public record Verify(boolean countMatch, Boolean checksumMatch) {}

    public record Drift(boolean detected, String note) {}

    public record Load(String source, Integer concurrency, Object mix) {}

    public record Batch(
            boolean stopOnFailure, int total, int applied, Integer failedSeq, int skipped,
            boolean halfApplied, String warning) {}

    public record TimelinePoint(
            int tOffsetMs, Integer seq, Integer mdlQueueLen, BigDecimal qps, Integer p99Ms) {}

    public record Fingerprint(String sha256, String reproduceCommand) {}

    public record StageTrackPoint(String code, String label, String status, long durationMs) {}

    public record StatementReport(
            int seq,
            String rawSql,
            Obj object,
            String ddlType,
            Parse parse,
            Execution execution,
            Reconstruction reconstruction,
            Lock lock,
            Performance performance,
            Binlog binlog,
            Reversibility reversibility,
            StaticPrecheck staticPrecheck) {}

    public record Obj(String schema, String name) {}

    public record Parse(String status, String parser, List<ParseIssueView> issues) {}

    public record ParseIssueView(String code, String message, Integer line) {}

    public record Execution(
            String status, Long elapsedClientMs, Integer errno, String sqlstate,
            String errorMessageRaw, int lockWaitTimeoutS) {}

    public record Reconstruction(
            String rebuilt, String actualAlgorithm, String judgementStatus,
            List<Reason> unavailableReasons, TableId tableId, List<String> stageEvents,
            Probe probe) {}

    public record Reason(String code, String message, String evidenceRef) {}

    public record TableId(String before, String after, boolean aggregatedPartitions) {}

    public record Probe(ProbeLevel instant, ProbeLevel inplaceLockNone, ProbeLevel copy) {}

    public record ProbeLevel(Boolean supported, Integer errno, String message) {}

    public record Lock(Long blockedMs, Integer mdlPeakQueue, String mdlCurveRef) {}

    public record Performance(BigDecimal qpsAvg, BigDecimal qpsMin, Integer p50Ms, Integer p99Ms) {}

    public record Binlog(Long ddlSelfBytes, Long concurrentDmlBytes,
                         String positionBefore, String positionAfter) {}

    public record Reversibility(
            String clazz, Boolean reversible, Long truncatedRowsEstimate,
            String truncationProbeSql, List<String> warnings) {}

    public record StaticPrecheck(String expectedAlgorithm, String ruleVersion, Boolean matchObserved) {}
}
