package com.maz.rehearsal.workload;

import com.maz.rehearsal.clone.CloneHandle;
import com.maz.rehearsal.common.config.AppProperties;
import com.maz.rehearsal.exec.StatementOutcome;
import com.maz.rehearsal.web.ApiDtos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * VS-3 测量生命周期编排（编排器只在 QPS_IMPACT 目标语句前后调用本类）：
 * prepare（网络/账号/造数）→ {@link Measurement#start}（采样器+负载）→ warmup →
 * markDdlStart → 外层执行 DDL → markDdlEnd → {@link Measurement#collect}（等负载结束+分析+指纹）
 * → 外层 finally {@link #cleanup}（容器/网络）。
 *
 * <p>本类不执行 DDL：DDL 必须与 MDL 场景共用同一个 {@code executor.execute} 证据链
 * （errno/sqlstate/message/耗时原样落 statement_run 与报告），这里只负责时间窗口对齐。
 */
@Component
public class WorkloadRunner {

    private static final Logger log = LoggerFactory.getLogger(WorkloadRunner.class);

    private final WorkloadSourceRegistry registry;
    private final WorkloadFingerprintProbe fingerprintProbe;

    public WorkloadRunner(WorkloadSourceRegistry registry,
                          WorkloadFingerprintProbe fingerprintProbe) {
        this.registry = registry;
        this.fingerprintProbe = fingerprintProbe;
    }

    /** 已完成准备、尚未起负载的测量上下文。 */
    public record Prepared(WorkloadOptions options, WorkloadSource source, CloneHandle handle,
                           String schema, String table, int targetSeq,
                           WorkloadSource.Preparation preparation) {}

    public Prepared prepare(ApiDtos.ScenarioRequest scenario, AppProperties props,
                            CloneHandle handle, String schema, String table, int targetSeq) {
        WorkloadOptions opts = WorkloadOptions.resolve(props.workload(), scenario.workload(),
                handle.runCode(), handle, schema);
        WorkloadSource source = registry.require(opts.source());
        WorkloadSource.Preparation prep;
        try {
            prep = source.prepare(opts, handle);
        } catch (Exception e) {
            if (e instanceof RuntimeException re) {
                throw re;
            }
            throw new SysbenchWorkloadSource.WorkloadException("WORKLOAD_PREPARE_FAILED",
                    "负载准备失败: " + e.getMessage(), e);
        }
        return new Prepared(opts, source, handle, schema, table, targetSeq, prep);
    }

    /** 启动 1s 服务端采样器与持续负载；返回的 Measurement 必须在 finally 中 close 或 collect。 */
    public Measurement start(Prepared p) throws Exception {
        DbMetricsSampler sampler = DbMetricsSampler.start(p.handle(), p.schema(), p.table(),
                p.options().reportIntervalS());
        long sysbenchStartOffset = sampler.offsetNow();
        WorkloadSource.LoadSession session;
        try {
            session = p.source().startLoad(p.options());
        } catch (Exception e) {
            sampler.close();
            throw e;
        }
        return new Measurement(p, sampler, session, sysbenchStartOffset, fingerprintProbe);
    }

    public void cleanup(Prepared p) {
        if (p == null) {
            return;
        }
        try {
            p.source().cleanup(p.options(), p.handle());
        } catch (Exception e) {
            log.warn("[{}] 负载资源清理异常: {}", p.handle().runCode(), e.getMessage());
        }
    }

    /** 一次进行中的测量；方法调用顺序由 RehearsalOrchestrator 保证。 */
    public static final class Measurement implements AutoCloseable {
        private final Prepared prepared;
        private final DbMetricsSampler sampler;
        private final WorkloadSource.LoadSession session;
        private final long sysbenchStartOffsetMs;
        private final WorkloadFingerprintProbe fingerprintProbe;

        private long ddlStartOffsetMs;
        private long ddlEndOffsetMs;
        private boolean finished;

        private Measurement(Prepared prepared, DbMetricsSampler sampler,
                            WorkloadSource.LoadSession session, long sysbenchStartOffsetMs,
                            WorkloadFingerprintProbe fingerprintProbe) {
            this.prepared = prepared;
            this.sampler = sampler;
            this.session = session;
            this.sysbenchStartOffsetMs = sysbenchStartOffsetMs;
            this.fingerprintProbe = fingerprintProbe;
        }

        public void warmup() throws InterruptedException {
            int warmupS = prepared.options().warmupS();
            log.info("[{}] 负载预热 {}s（不计 DDL 窗口）", prepared.handle().runCode(), warmupS);
            Thread.sleep(warmupS * 1000L);
        }

        public void markDdlStart() {
            this.ddlStartOffsetMs = sampler.offsetNow();
        }

        public void markDdlEnd() {
            this.ddlEndOffsetMs = sampler.offsetNow();
        }

        /** 等 sysbench 自然结束（durationS 覆盖恢复窗口），汇总分析与指纹。 */
        public WorkloadEvidence collect(StatementOutcome ddlOutcome) throws Exception {
            WorkloadSource.LoadOutput output =
                    session.await(prepared.options().runTimeoutS() + 60L);
            List<DbMetricsSampler.Point> points = sampler.points();
            sampler.close();
            finished = true;

            WorkloadOptions opts = prepared.options();
            WorkloadFingerprintProbe.Fingerprint fp =
                    fingerprintProbe.probe(prepared.handle(), opts);
            boolean lockAcquired = ddlOutcome != null && ddlOutcome.applied();

            ImpactAnalyzer.Summary summary = ImpactAnalyzer.analyze(
                    opts, points, output.result().intervals(), sysbenchStartOffsetMs,
                    ddlStartOffsetMs, ddlEndOffsetMs, lockAcquired,
                    ddlOutcome == null ? null : ddlOutcome.errno(),
                    ddlOutcome == null ? null : ddlOutcome.sqlState(),
                    ddlOutcome == null ? null : ddlOutcome.elapsedClientMs(),
                    fp.complete());

            List<String> caveats = new ArrayList<>();
            caveats.add("服务端 QPS=Δ(Com_select+Com_insert+Com_update+Com_delete+Com_replace)、"
                    + "TPS=Δ(Com_commit+Com_rollback)，来自 SHOW GLOBAL STATUS"
                    + "（MySQL 8.0 的 performance_schema.global_status 不含 Com_* 计数器）；"
                    + "采样器自身约 2 次 Com_select/秒（MDL/锁等待查询），对 QPS 有 ≤2 的微污染；"
                    + "该口径与 sysbench 客户端 qps（含 BEGIN/COMMIT 等 other 语句）不同，两列不可直接互换");
            caveats.add("客户端 P99 interval 与 DDL 窗口按秒级时钟对齐，容器/线程启动引入 ≤2s 偏移");
            if (output.result().parseWarnings() != null) {
                caveats.addAll(output.result().parseWarnings());
            }
            long incomplete = points.stream().filter(pt -> !pt.complete()).count();
            if (incomplete > 0) {
                caveats.add(incomplete + " 个服务端采样点不完整（对应指标为 null，未补零）");
            }
            if (!output.result().histogram().isEmpty()) {
                // --percentile=99 时 sysbench 末段只打印 99th percentile 显式行，
                // parser 的 P95 必然来自 histogram 桶累计近似（桶上界粒度），必须显式声明
                caveats.add("P95 由 sysbench histogram 桶累计近似（桶上界粒度）；"
                        + "P99=" + opts.percentile() + " 为末段显式统计行，非近似");
            }

            return new WorkloadEvidence(opts, prepared.preparation(),
                    prepared.schema(), prepared.table(),
                    prepared.targetSeq(), sysbenchStartOffsetMs, ddlStartOffsetMs, ddlEndOffsetMs,
                    ddlOutcome, lockAcquired, points, output.result(), fp, summary,
                    output.rawLog(), prepared.preparation().prepareLog(), List.copyOf(caveats));
        }

        /** 异常路径：不等负载自然结束，取消并关采样器。 */
        @Override
        public void close() {
            if (finished) {
                return;
            }
            try {
                session.cancel();
            } catch (Exception ignored) {
                // best-effort
            }
            sampler.close();
        }
    }
}
