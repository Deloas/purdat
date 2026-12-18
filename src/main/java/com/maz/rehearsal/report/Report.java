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
        List<StageTrackPoint> stageTrack,
        LongTrxPrecheck longTransactionPrecheck,
        MdlScenario mdlScenario,
        // VS-3：QPS_IMPACT 场景的负载影响测量（非该场景为 null）
        WorkloadImpact workloadImpact,
        // VS-8：同一 ChangeSet 的独立克隆重复测量汇总；repeat=1 也带 n=1 块，旧 run 反序列化为 null
        RepeatMeasurement repeatMeasurement,
        // VS-9：可比性标注（测量时刻含时区/批次标识/批次内可比声明）；VS-9 之前的旧 JSON 反序列化为 null
        MeasurementContext measurementContext
) {

    /**
     * VS-9 可比性标注。每份新报告（含 repeat=1 单次 run 与每个 -Rk 子 run）都必须携带；
     * VS-9 之前落盘的历史报告反序列化时为 null，由 Markdown/前端走「旧报告」兜底表达。
     *
     * <p>{@code measuredAt} 为带 UTC 偏移的 ISO-8601 时刻（报告装配完成瞬间，JVM 默认时区）；
     * {@code batchId} 是测量批次标识：repeat&gt;1 的整组与每个子轮都等于父 runCode，
     * 单次运行等于自身 runCode；{@code parentRunCode}/{@code repeatIndex} 仅子轮非空。
     */
    public record MeasurementContext(
            String measuredAt,
            String zoneId,
            String batchId,
            String parentRunCode,
            Integer repeatIndex,
            Integer repeatCount,
            String notice) {

        /** 重复批次（含父报告与子轮）统一声明：跨批次/跨时段不得直接比较。 */
        public static final String BATCH_NOTICE =
                "本结果仅在本次批次内可比：同一批次内各轮共享 ChangeSet、seed、参数与环境指纹；"
                        + "跨批次、跨时段的运行受机器负载与环境漂移影响，历史跨时段测量已观测到显著波动，"
                        + "不得直接比较或合并。";

        /** 单次运行（repeat=1 或历史 run）声明：它自己就是一个单轮批次，不与其他时段比较。 */
        public static final String SINGLE_NOTICE =
                "本结果为单次测量，仅在本次运行所属批次（其自身 runCode）内可比；"
                        + "不与其他时段、其他批次的运行直接比较或合并。";

        private static final java.time.format.DateTimeFormatter ISO_OFFSET =
                java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME;

        public static String nowIso() {
            return java.time.OffsetDateTime.now(java.time.ZoneId.systemDefault()).format(ISO_OFFSET);
        }

        public static String epochIso(long epochMillis) {
            return java.time.OffsetDateTime.ofInstant(
                            java.time.Instant.ofEpochMilli(epochMillis),
                            java.time.ZoneId.systemDefault())
                    .format(ISO_OFFSET);
        }

        public static String systemZoneId() {
            return java.time.ZoneId.systemDefault().getId();
        }
    }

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
            long startContainerMs, long logicalCloneMs, long verifyMs,
            // VS-2：克隆路径模式字段（请求路径/实际路径/降级原因）+ CLONE 物理路径实测段
            String requestedMethod, String actualMethod, String fallbackReason,
            Long physicalCloneMs, Long physicalCloneBytes, Long datadirPrepareMs) {}

    /** 执行前 innodb_trx 长事务预检（VS-2）。status: CLEAN/WARN/BLOCKED/SCENARIO/UNAVAILABLE。 */
    public record LongTrxPrecheck(
            String status, long thresholdSeconds, boolean hit, boolean ddlBlocked,
            boolean scenarioInduced, String warning, List<LongTrxView> transactions) {}

    public record LongTrxView(
            String trxId, String mysqlThreadId, long ageSeconds, String state,
            String query, long rowsLocked, long rowsModified) {}

    /** VS-2 MDL_LOCK_WAIT 场景证据；非该场景时整个字段为 null。 */
    public record MdlScenario(
            String type, int targetSeq, String targetSchema, String targetTable,
            int lockWaitTimeoutS, MdlHolder holder, MdlDdlWait ddlWait, MdlProbe blockingProbe,
            int peakPendingMdl, List<MdlSample> samples, String conclusion) {}

    public record MdlHolder(long mysqlThreadId, String holdSql, Long trxAgeSecondsAtDdl) {}

    public record MdlDdlWait(
            Integer errno, String sqlstate, String messageRaw, long waitedClientMs,
            boolean lockWaitTimeout, Integer configuredTimeoutS) {}

    public record MdlProbe(String sql, boolean completed, Long observedMs, String outcome) {}

    public record MdlSample(long tOffsetMs, int pending, int granted, String waitingThreadIds) {}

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

    /**
     * VS-3 QPS 影响测量完整证据块。复现字段（threads/duration/warmup/tableSize/seed/interval/
     * image/script/精确命令）、六项指纹、DDL 窗口、时序点、峰值、恢复判据与规定句式结论全部落 JSON。
     */
    public record WorkloadImpact(
            String source,
            String sourceImage,
            String sysbenchVersion,
            String script,
            Integer threads,
            Integer durationS,
            Integer warmupS,
            Integer reportIntervalS,
            Integer tables,
            Integer tableSize,
            Long seed,
            String runCommand,
            String prepareCommand,
            WorkloadFingerprint fingerprint,
            String targetSchema,
            String targetTable,
            Integer targetSeq,
            Long sysbenchStartOffsetMs,
            Long ddlStartOffsetMs,
            Long ddlEndOffsetMs,
            Long ddlWaitedClientMs,
            Boolean lockAcquired,
            Integer ddlLockWaitTimeoutCapS,
            Integer ddlErrno,
            String ddlSqlstate,
            String ddlMessageRaw,
            BigDecimal baselineQps,
            BigDecimal troughQps,
            BigDecimal dropPct,
            BigDecimal recoverySeconds,
            Boolean recovered,
            String recoveryCriterion,
            BigDecimal p99BeforeMs,
            BigDecimal p99DuringMaxMs,
            BigDecimal p99AfterMs,
            BigDecimal p95WholeRunMs,
            BigDecimal p99WholeRunMs,
            Integer peakConnections,
            Integer peakThreadsRunning,
            Integer peakMdlPending,
            Integer peakLockWaits,
            List<WorkloadPoint> series,
            List<SysbenchInterval> sysbenchIntervals,
            String sysbenchRawLog,
            String prepareLog,
            String conclusion,
            String conclusionLevel,
            List<String> caveats) {}

    /** VS-3 性能指纹：六项必需字段（mysqlVersion/bufferPool/flushMethod/ioCapacity/disk/concurrency）。 */
    public record WorkloadFingerprint(
            String mysqlVersion, Long bufferPoolBytes, String flushMethod, Integer ioCapacity,
            String disk, String diskProbeCommand, Integer concurrency,
            boolean complete, List<String> missingFields) {}

    /** 服务端 1s 采样点（与 DDL 窗口同一采样时钟）。 */
    public record WorkloadPoint(
            long offsetMs, BigDecimal qps, BigDecimal tps,
            Integer threadsConnected, Integer threadsRunning,
            Integer mdlPending, Integer lockWaits, boolean complete) {}

    /** sysbench 客户端 interval 点（P99 来自 --percentile=99 的行内延迟）。 */
    public record SysbenchInterval(
            int second, Integer threads, BigDecimal tps, BigDecimal qps,
            BigDecimal latencyP99Ms, BigDecimal errorsPerSec) {}

    /**
     * VS-8 重复测量协议块。每一轮都是独立一次性克隆、DDL 在该克隆上只执行一次；
     * {@link #attempts} 逐轮保留真实观测（审计入口），{@link #stats} 仅在指纹跨轮可比时计算。
     * 汇总值是计算统计量，任何字段都不得表述为某一次实测。
     */
    public record RepeatMeasurement(
            int requestedRepeats,
            int completedRepeats,
            int sampleCount,
            // COMPARABLE：跨轮指纹一致可汇总；INCOMPARABLE：版本/参数漂移，stats 必须为 null
            String comparabilityStatus,
            List<String> incomparableReasons,
            String statisticBasis,
            List<RepeatAttempt> attempts,
            // key 为 RepeatAggregator 的指标键（dropPct/baselineQps/...）；不可比或无有效样本时为 null
            java.util.Map<String, MetricStat> stats,
            // VS-9：批次标识（=父 runCode）、批次起止时刻（带偏移 ISO）、时区与批次内可比声明
            String batchId,
            String batchStartedAt,
            String batchFinishedAt,
            String zoneId,
            String comparabilityNotice) {}

    /** 单轮（独立子 run）的真实观测摘要；metrics 只放该轮 Report 中实际存在的数值。 */
    public record RepeatAttempt(
            int index,
            String runCode,
            String status,
            String errorCode,
            Long wallDurationMs,
            java.util.Map<String, BigDecimal> metrics,
            String fingerprintSha256,
            String cloneMethod,
            java.util.Map<String, String> fingerprint,
            // VS-9：该轮完成时刻（带偏移 ISO-8601），证明三次重复是同批次内连续测量
            String measuredAt) {}

    /**
     * 同一指标跨轮的描述统计。n&lt;3 时 {@link #dispersionAssessed}=false 且
     * range/sampleStddev 为 null（样本不足，不输出离散度结论）；median/min/max 仍如实给出。
     */
    public record MetricStat(
            String metric,
            int n,
            BigDecimal median,
            BigDecimal min,
            BigDecimal max,
            BigDecimal range,
            BigDecimal sampleStddev,
            boolean dispersionAssessed,
            String note) {}
}
