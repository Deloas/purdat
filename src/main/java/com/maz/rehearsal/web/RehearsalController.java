package com.maz.rehearsal.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.maz.rehearsal.adapter.ExtractedScript;
import com.maz.rehearsal.adapter.PasteChangeAdapter;
import com.maz.rehearsal.common.model.ParseIssue;
import com.maz.rehearsal.common.model.SourceRef;
import com.maz.rehearsal.common.util.Json;
import com.maz.rehearsal.orchestrator.RehearsalOrchestrator;
import com.maz.rehearsal.orchestrator.RunRegistry;
import com.maz.rehearsal.orchestrator.TargetProbe;
import com.maz.rehearsal.report.Report;
import com.maz.rehearsal.store.RunRow;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** HTTP 契约（规格 §6：提交 + 1s 轮询；预览同步不落库）。 */
@RestController
@RequestMapping("/api")
public class RehearsalController {

    private final RehearsalOrchestrator orchestrator;
    private final PasteChangeAdapter pasteAdapter;
    private final TargetProbe targetProbe;

    public RehearsalController(RehearsalOrchestrator orchestrator,
                               PasteChangeAdapter pasteAdapter, TargetProbe targetProbe) {
        this.orchestrator = orchestrator;
        this.pasteAdapter = pasteAdapter;
        this.targetProbe = targetProbe;
    }

    @PostMapping("/parse-preview")
    public ApiDtos.PreviewResponse parsePreview(@RequestBody ApiDtos.PreviewRequest request) {
        String text = request == null || request.sql() == null ? "" : request.sql();
        ExtractedScript ext = pasteAdapter.extract(SourceRef.paste(text));

        List<ApiDtos.PreviewItem> items = new ArrayList<>();
        Set<String> tables = new LinkedHashSet<>();
        for (var d : ext.statements()) {
            String schema = d.object() == null ? null : d.object().schema();
            String name = d.object() == null ? null : d.object().name();
            if (name != null && !name.isBlank()) {
                tables.add(schema == null || schema.isBlank() ? name : schema + "." + name);
            }
            List<ApiDtos.Issue> issues = new ArrayList<>();
            for (ParseIssue i : d.issues()) {
                issues.add(new ApiDtos.Issue(i.code(), i.message(), i.line()));
            }
            items.add(new ApiDtos.PreviewItem(d.seq(), d.kind(), d.rawSql(), schema, name,
                    d.parseStatus().name(), d.startLine(), d.endLine(), d.routineBody(), issues));
        }

        List<ApiDtos.Issue> globalIssues = ext.globalIssues().stream()
                .map(i -> new ApiDtos.Issue(i.code(), i.message(), i.line())).toList();

        String sameTableNote = null;
        if (items.size() >= 2) {
            String t0 = items.get(0).objectName();
            String t1 = items.get(1).objectName();
            if (t0 != null && t0.equalsIgnoreCase(t1)) {
                sameTableNote = "第 2 条与第 1 条对象相同";
            } else if (tables.size() > 1) {
                sameTableNote = "识别到跨表语句；VS-1 推荐单表批次（多表通用执行已预留）";
            }
        }
        return new ApiDtos.PreviewResponse(items.size(), List.copyOf(items),
                ext.ignoredStatements(), globalIssues, List.copyOf(tables), sameTableNote);
    }

    @PostMapping("/runs")
    public ApiDtos.SubmitResponse submit(@RequestBody ApiDtos.SubmitRequest request) {
        return new ApiDtos.SubmitResponse(orchestrator.submit(request));
    }

    @GetMapping("/runs/{runCode}")
    public ApiDtos.RunViewResponse getRun(@PathVariable String runCode) {
        RunRegistry.Progress p = orchestrator.liveProgress(runCode);
        if (p != null) {
            List<ApiDtos.StageTrack> track = p.stages().stream()
                    .map(s -> new ApiDtos.StageTrack(s.code(), s.label(), s.status(), s.durationMs()))
                    .toList();
            return new ApiDtos.RunViewResponse(runCode, p.status(), p.currentStage(),
                    p.queuedReason(), track, p.report(), p.errorCode(), p.errorMessage());
        }

        RunRow row = orchestrator.persistedRun(runCode);
        if (row == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "run 不存在: " + runCode);
        }
        Report report = null;
        if (row.reportJson() != null && !row.reportJson().isBlank()) {
            try {
                report = Json.mapper().readValue(row.reportJson(), Report.class);
            } catch (Exception e) {
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                        "report_json 反序列化失败: " + e.getMessage());
            }
        }
        List<ApiDtos.StageTrack> track = report == null || report.stageTrack() == null
                ? List.of()
                : report.stageTrack().stream()
                .map(s -> new ApiDtos.StageTrack(s.code(), s.label(), s.status(), s.durationMs()))
                .toList();
        return new ApiDtos.RunViewResponse(runCode, row.status(), null, null, track,
                report, row.errorCode(), row.errorMessage());
    }

    @GetMapping("/runs")
    public List<ApiDtos.RunSummary> recentRuns() {
        List<ApiDtos.RunSummary> out = new ArrayList<>();
        // VS-8：一次重复测量会产生 N 个 -Rk 子 run；它们是父 run 的审计明细，
        // 不占据首页「最近运行」列表，故多取一些再过滤。
        for (RunRow row : orchestrator.recentRuns(50)) {
            if (RehearsalOrchestrator.isAttemptRunCode(row.runCode())) {
                continue;
            }
            if (out.size() >= 10) {
                break;
            }
            String conclusion = null;
            String verdict = null;
            Integer total = null;
            Integer applied = null;
            Integer failedSeq = null;
            Integer skipped = null;
            if (row.reportJson() != null && !row.reportJson().isBlank()) {
                try {
                    JsonNode root = Json.mapper().readTree(row.reportJson());
                    conclusion = text(root, "conclusionLevel");
                    verdict = text(root, "verdictStatus");
                    JsonNode batch = root.get("batch");
                    if (batch != null) {
                        total = intOrNull(batch, "total");
                        applied = intOrNull(batch, "applied");
                        failedSeq = intOrNull(batch, "failedSeq");
                        skipped = intOrNull(batch, "skipped");
                    }
                } catch (Exception ignored) {
                    // 列表接口不因单行坏 JSON 失败
                }
            }
            String createdAt = row.createdAt() == null ? null : row.createdAt().toString();
            out.add(new ApiDtos.RunSummary(row.runCode(), row.status(), conclusion, verdict,
                    row.durationMs(), createdAt, total, applied, failedSeq, skipped));
        }
        return out;
    }

    @GetMapping("/target")
    public ApiDtos.TargetStatus target() {
        TargetProbe.TargetInfo info = targetProbe.probe();
        return new ApiDtos.TargetStatus(info.name(), info.reachable(), info.mysqlVersion(),
                info.sqlMode(), info.defaultSchema(), info.baselineHash(), info.error());
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static Integer intOrNull(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asInt();
    }
}
