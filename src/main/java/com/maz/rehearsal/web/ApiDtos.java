package com.maz.rehearsal.web;

import com.maz.rehearsal.report.Report;

import java.util.List;

/** HTTP 契约（前端两轮询接口 + 预览 + 目标状态 + 最近运行）。 */
public final class ApiDtos {
    private ApiDtos() {}

    public record SubmitRequest(String sql, String title, Long seed,
                                String sqlMode, String declaredSchemaHash) {}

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
