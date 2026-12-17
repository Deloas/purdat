package com.maz.rehearsal.workload;

import com.maz.rehearsal.exec.StatementOutcome;

import java.util.List;

/**
 * VS-3 一次 QPS_IMPACT 测量的全部原始证据（编排器填充，ReportAssembler 映射进报告契约）。
 * 保留原始 sysbench 文本与全部采样点，报告 JSON/Markdown 可追溯，禁止只留结论数字。
 */
public record WorkloadEvidence(
        WorkloadOptions options,
        WorkloadSource.Preparation preparation,
        String targetSchema,
        String targetTable,
        int targetSeq,
        long sysbenchStartOffsetMs,
        long ddlStartOffsetMs,
        long ddlEndOffsetMs,
        StatementOutcome ddlOutcome,
        boolean lockAcquired,
        List<DbMetricsSampler.Point> points,
        SysbenchOutputParser.SysbenchResult sysbench,
        WorkloadFingerprintProbe.Fingerprint fingerprint,
        ImpactAnalyzer.Summary summary,
        String sysbenchRawLog,
        String prepareLog,
        List<String> caveats) {
}
