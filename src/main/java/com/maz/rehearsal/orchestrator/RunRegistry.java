package com.maz.rehearsal.orchestrator;

import com.maz.rehearsal.report.Report;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进程内运行态注册表（规格 §6：前端 1s 轮询，不引入 SSE）。
 * 终态报告以数据库 report_json 为持久真相；注册表只负责运行中的阶段轨道与轮询快照。
 */
@Component
public class RunRegistry {

    private final Map<String, Progress> runs = new ConcurrentHashMap<>();

    public Progress create(String runCode, long runId) {
        Progress p = new Progress(runCode, runId);
        runs.put(runCode, p);
        return p;
    }

    public Progress get(String runCode) {
        return runs.get(runCode);
    }

    public static final class Progress {
        private final String runCode;
        private final long runId;
        private volatile String status = "QUEUED";
        private volatile String currentStage;
        private volatile String queuedReason;
        private volatile String errorCode;
        private volatile String errorMessage;
        private volatile Report report;
        private final List<Report.StageTrackPoint> stages =
                Collections.synchronizedList(new java.util.ArrayList<>());
        private final Map<String, Long> stageStartNanos = new ConcurrentHashMap<>();

        Progress(String runCode, long runId) {
            this.runCode = runCode;
            this.runId = runId;
        }

        public void stageStart(String code, String label) {
            stageStartNanos.put(code, System.nanoTime());
            currentStage = label;
        }

        public void stageEnd(String code, String label, String status) {
            Long t = stageStartNanos.remove(code);
            long ms = t == null ? 0L : Math.max(0L, (System.nanoTime() - t) / 1_000_000L);
            synchronized (stages) {
                stages.removeIf(s -> s.code().equals(code));
                stages.add(new Report.StageTrackPoint(code, label, status, ms));
            }
            currentStage = null;
        }

        /** 克隆段耗时由 CloneHandle 实测带入（计时发生在 provisioner 内）。 */
        public void addPoint(Report.StageTrackPoint point) {
            synchronized (stages) {
                stages.removeIf(s -> s.code().equals(point.code()));
                stages.add(point);
            }
        }

        /**
         * VS-8：重复测量每轮开始前清空上一轮的阶段轨道，
         * 避免 R1 的 PHYSICAL_CLONE 等点残留进 R2 报告；已装配的 Report 持有独立 List 副本，不受影响。
         */
        public void resetStages() {
            synchronized (stages) {
                stages.clear();
            }
            stageStartNanos.clear();
            currentStage = null;
        }

        public String runCode() { return runCode; }
        public long runId() { return runId; }
        public String status() { return status; }
        public void status(String s) { this.status = s; }
        public String currentStage() { return currentStage; }
        public void currentStage(String stage) { this.currentStage = stage; }
        public String queuedReason() { return queuedReason; }
        public void queuedReason(String r) { this.queuedReason = r; }
        public String errorCode() { return errorCode; }
        public void errorCode(String c) { this.errorCode = c; }
        public String errorMessage() { return errorMessage; }
        public void errorMessage(String m) { this.errorMessage = m; }
        public Report report() { return report; }
        public void report(Report r) { this.report = r; }
        public List<Report.StageTrackPoint> stages() {
            synchronized (stages) {
                return List.copyOf(stages);
            }
        }
    }
}
