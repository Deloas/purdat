package com.maz.rehearsal.web;

import com.maz.rehearsal.report.Report;

import java.util.List;

/** HTTP 契约（前端两轮询接口 + 预览 + 目标状态 + 最近运行）。 */
public final class ApiDtos {
    private ApiDtos() {}

    public record SubmitRequest(String sql, String title, Long seed,
                                String sqlMode, String declaredSchemaHash,
                                // VS-2：可选单次覆盖克隆路径（CLONE|LOGICAL）；null 取 app.clone.method
                                String cloneMethod,
                                // VS-2：可选锁场景，目前支持 {"type":"MDL_LOCK_WAIT", ...}
                                ScenarioRequest scenario,
                                // VS-8：重复测量轮数（每轮独立克隆串行）；null 取默认 3，快速模式传 1，允许 1..5
                                Integer repeat) {}

    /**
     * 演练场景参数。
     * @param type              MDL_LOCK_WAIT（VS-2）或 QPS_IMPACT（VS-3）
     * @param lockWaitTimeoutS   DDL 会话 lock_wait_timeout（MDL 场景；null 用执行配置）
     * @param holderWarmupMs     MDL 持锁后预热毫秒，使 innodb_trx 年龄越过长事务阈值
     * @param targetSchema       目标表 schema（null 取 DDL 解析出的对象）
     * @param targetTable        目标表名（null 取第一条带对象的 DDL）
     * @param workload           QPS_IMPACT 场景的负载参数（null 字段回退 app.workload 默认值）
     */
    public record ScenarioRequest(String type, Integer lockWaitTimeoutS, Integer holderWarmupMs,
                                  String targetSchema, String targetTable,
                                  WorkloadRequest workload) {}

    /**
     * VS-3 QPS 影响测量的请求级覆盖项；全部可空，空则用 app.workload。
     * 表规模/seed/并发/时长都是可复现字段，请求可显式指定并原样落报告。
     */
    public record WorkloadRequest(String source, Integer threads, Integer durationS,
                                  Integer warmupS, Integer tableSize, Long seed,
                                  Integer reportIntervalS, String script,
                                  Integer ddlLockWaitTimeoutS, Double recoveryThreshold,
                                  Integer recoveryConsecutive) {}

    public record SubmitResponse(String runCode) {}

    public record PreviewRequest(String sql) {}

    public record Issue(String code, String message, Integer line) {}

    public record PreviewItem(int seq, String ddlType, String rawSql,
                              String objectSchema, String objectName, String parseStatus,
                              int startLine, int endLine, boolean routineBody, List<Issue> issues) {}

    public record PreviewResponse(int statementCount, List<PreviewItem> statements,
                                  List<String> ignoredStatements, List<Issue> issues,
                                  List<String> tables, String sameTableNote) {}

    public record StageTrack(String code, String label, String status, long durationMs) {}

    public record RunViewResponse(String runCode, String status, String currentStage,
                                  String queuedReason, List<StageTrack> stageTrack,
                                  Report report, String errorCode, String errorMessage) {}

    public record TargetStatus(String name, boolean reachable, String mysqlVersion,
                               String sqlMode, String defaultSchema, String baselineHash,
                               String error) {}

    public record RunSummary(String runCode, String status, String conclusionLevel,
                             String verdictStatus, Long durationMs, String createdAt,
                             Integer total, Integer applied, Integer failedSeq, Integer skipped) {}
}
