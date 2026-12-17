package com.maz.rehearsal.lock;

import com.maz.rehearsal.clone.CloneHandle;
import com.maz.rehearsal.exec.StatementOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * VS-2 MDL / 锁等待场景执行器。
 *
 * <p>真实编排（不引入 sysbench/QPS）：
 * <pre>
 *   独立 holder 连接：BEGIN; SELECT * FROM t LIMIT 1 FOR UPDATE;   -- 持有表 MDL + 行锁
 *   预热至长事务阈值 → innodb_trx 预检（状态 SCENARIO，预期命中）
 *   后台 200ms 采样 performance_schema.metadata_locks（PENDING/GRANTED）
 *   DDL 连接（编排层）：SET lock_wait_timeout=Ns; ALTER ...        -- 真实排队/超时
 *   旁路探针连接：DDL 排队期间跑 SELECT COUNT(*) FROM t（2s 语句超时），
 *                验证「DDL 后面的查询也被堵住」
 *   DDL 返回后采集证据，最后 ROLLBACK holder 释放
 * </pre>
 * 所有额外连接都是一次性的，随克隆容器销毁；本类不做任何容器生命周期操作。
 */
@Component
public class MdlLockScenario {

    private static final Logger log = LoggerFactory.getLogger(MdlLockScenario.class);

    /** 旁路探针在 DDL 提交后延迟发起，确保排在 DDL 的 PENDING X 锁之后。 */
    private static final long PROBE_INITIAL_DELAY_MS = 400;
    private static final int PROBE_QUERY_TIMEOUT_S = 2;
    private static final long PROBE_GET_TIMEOUT_S = 5;
    private static final long SAMPLE_INTERVAL_MS = 200;
    private static final int MAX_SAMPLES = 120;

    private final LongTransactionPrecheck precheck;

    public MdlLockScenario(LongTransactionPrecheck precheck) {
        this.precheck = precheck;
    }

    /** 建立持有者并预热到阈值；返回活动上下文，必须 close。 */
    public Active prepare(CloneHandle handle, String schema, String table,
                          int lockWaitTimeoutS, long warmupMs, long trxThresholdS) {
        assertIdentifier(schema, "schema");
        assertIdentifier(table, "table");
        Active a = new Active(schema, table, lockWaitTimeoutS);
        a.jdbcUrl = handle.jdbcUrl();
        a.user = handle.user();
        a.password = handle.password();
        try {
            a.holder = DriverManager.getConnection(handle.jdbcUrl(), handle.user(), handle.password());
            a.holder.setAutoCommit(false);
            try (Statement st = a.holder.createStatement();
                 ResultSet rs = st.executeQuery("SELECT CONNECTION_ID()")) {
                rs.next();
                a.holderThreadId = rs.getLong(1);
            }
            a.holdSql = "SELECT * FROM `" + schema + "`.`" + table + "` LIMIT 1 FOR UPDATE";
            try (Statement st = a.holder.createStatement()) {
                st.execute(a.holdSql);
            }
            log.info("[mdl] holder thread={} 已持有 {}.{} 的 MDL/行锁，预热 {}ms 使事务达到长事务阈值",
                    a.holderThreadId, schema, table, warmupMs);
            if (warmupMs > 0) {
                Thread.sleep(warmupMs);
            }

            a.monitor = DriverManager.getConnection(handle.jdbcUrl(), handle.user(), handle.password());
            enableMdlInstrument(a.monitor);
            a.precheckSnapshot = precheck.scan(a.monitor, trxThresholdS, true, false);
            LongTransactionPrecheck.Row holderRow = findHolderTrx(a.precheckSnapshot, a.holderThreadId);
            a.trxAgeSecondsAtDdl = holderRow == null ? null : holderRow.ageSeconds();

            a.sampler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "mdl-sampler-" + handle.runCode());
                t.setDaemon(true);
                return t;
            });
            a.samplerFuture = a.sampler.scheduleAtFixedRate(
                    () -> sampleOnce(a), 0, SAMPLE_INTERVAL_MS, TimeUnit.MILLISECONDS);
            return a;
        } catch (Exception e) {
            close(a);
            throw new IllegalStateException("MDL 场景夹具建立失败: " + e.getMessage(), e);
        }
    }

    /** 紧贴 DDL execute 之前调用：启动旁路阻塞探针。 */
    public void beforeDdl(Active a) {
        a.ddlStartEpochMs = System.currentTimeMillis();
        a.ddlStartNanos = System.nanoTime();
        a.probeExec = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "mdl-probe-" + a.schema);
            t.setDaemon(true);
            return t;
        });
        a.probeFuture = a.probeExec.submit(() -> runBlockingProbe(a));
    }

    /** DDL 返回后调用：停采样、收探针、组装证据。 */
    public MdlEvidence collect(Active a, int targetSeq, StatementOutcome outcome) {
        if (a.samplerFuture != null) {
            a.samplerFuture.cancel(false);
        }
        if (a.sampler != null) {
            a.sampler.shutdownNow();
        }
        ProbeResult probe;
        try {
            probe = a.probeFuture == null
                    ? new ProbeResult(false, null, "探针未启动")
                    : a.probeFuture.get(PROBE_GET_TIMEOUT_S, TimeUnit.SECONDS);
        } catch (TimeoutException te) {
            probe = new ProbeResult(false, null, "探针结果收集超时（探针线程仍被数据库阻塞，随容器销毁释放）");
            if (a.probeFuture != null) {
                a.probeFuture.cancel(true);
            }
        } catch (Exception e) {
            probe = new ProbeResult(false, null, "探针收集异常: " + e.getMessage());
        }
        if (a.probeExec != null) {
            a.probeExec.shutdownNow();
        }

        long waitedMs = outcome == null ? -1 : outcome.elapsedClientMs();
        boolean timeout = outcome != null && outcome.errno() != null && outcome.errno() == 1205;
        int peak = a.samples.stream().mapToInt(MdlEvidence.Sample::pending).max().orElse(0);

        String conclusion = conclude(a.lockWaitTimeoutS, waitedMs, timeout,
                outcome == null ? null : outcome.errno(), peak,
                probe.completed(), probe.observedMs(), probe.outcome());

        return new MdlEvidence(targetSeq, a.schema, a.table, a.lockWaitTimeoutS,
                a.holderThreadId, a.holdSql, a.trxAgeSecondsAtDdl,
                outcome == null ? null : outcome.errno(),
                outcome == null ? null : outcome.sqlState(),
                outcome == null ? null : outcome.messageRaw(),
                waitedMs, timeout,
                "SELECT COUNT(*) FROM `" + a.schema + "`.`" + a.table + "`",
                probe.completed(), probe.observedMs(), probe.outcome(),
                peak, List.copyOf(a.samples), conclusion);
    }

    /** 释放持有者与全部辅助连接（幂等，best-effort）。 */
    public void close(Active a) {
        if (a == null) {
            return;
        }
        if (a.samplerFuture != null) {
            a.samplerFuture.cancel(true);
        }
        if (a.sampler != null) {
            a.sampler.shutdownNow();
        }
        if (a.probeFuture != null) {
            a.probeFuture.cancel(true);
        }
        if (a.probeExec != null) {
            a.probeExec.shutdownNow();
        }
        if (a.holder != null) {
            try {
                a.holder.rollback();
            } catch (SQLException ignored) {
                // 连接可能已随容器销毁
            }
            try {
                a.holder.close();
            } catch (SQLException ignored) {
                // 同上
            }
        }
        if (a.monitor != null) {
            try {
                a.monitor.close();
            } catch (SQLException ignored) {
                // 同上
            }
        }
    }

    // ------------------------------------------------------------------
    // 内部实现
    // ------------------------------------------------------------------

    private void enableMdlInstrument(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            // metadata_locks 的 wait/lock/metadata/sql/mdl instrument 在 8.0 默认开启，显式保证
            st.execute("UPDATE performance_schema.setup_instruments SET ENABLED='YES', TIMED='YES' "
                    + "WHERE NAME='wait/lock/metadata/sql/mdl'");
        }
    }

    private LongTransactionPrecheck.Row findHolderTrx(LongTransactionPrecheck.Snapshot snapshot,
                                                       long threadId) {
        if (snapshot == null) {
            return null;
        }
        return snapshot.transactions().stream()
                .filter(r -> String.valueOf(threadId).equals(r.mysqlThreadId()))
                .findFirst().orElse(null);
    }

    private void sampleOnce(Active a) {
        if (a.monitor == null || a.samples.size() >= MAX_SAMPLES) {
            return;
        }
        List<String> waiting = new ArrayList<>();
        int pending = 0;
        int granted = 0;
        long t = System.currentTimeMillis() - a.ddlStartEpochMs;
        String sql = """
                SELECT m.LOCK_STATUS, t.PROCESSLIST_ID
                FROM performance_schema.metadata_locks m
                LEFT JOIN performance_schema.threads t ON t.THREAD_ID = m.OWNER_THREAD_ID
                WHERE m.OBJECT_SCHEMA = ? AND m.OBJECT_NAME = ? AND m.OBJECT_TYPE = 'TABLE'
                """;
        try (PreparedStatement ps = a.monitor.prepareStatement(sql)) {
            ps.setString(1, a.schema);
            ps.setString(2, a.table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String status = rs.getString(1);
                    long pid = rs.getLong(2);
                    if ("PENDING".equalsIgnoreCase(status)) {
                        pending++;
                        waiting.add(String.valueOf(pid));
                    } else if ("GRANTED".equalsIgnoreCase(status)) {
                        granted++;
                    }
                }
            }
            synchronized (a.samples) {
                a.samples.add(new MdlEvidence.Sample(
                        Math.max(0, t), pending, granted, String.join(",", waiting)));
            }
        } catch (SQLException e) {
            log.debug("[mdl] metadata_locks 采样失败（不影响主证据）: {}", e.getMessage());
        }
    }

    private ProbeResult runBlockingProbe(Active a) {
        try {
            Thread.sleep(PROBE_INITIAL_DELAY_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ProbeResult(false, null, "探针在发起前被中断");
        }
        long t0 = System.currentTimeMillis();
        String sql = "SELECT COUNT(*) FROM `" + a.schema + "`.`" + a.table + "`";
        try (Connection c = DriverManager.getConnection(a.jdbcUrl, a.user, a.password);
             Statement st = c.createStatement()) {
            st.setQueryTimeout(PROBE_QUERY_TIMEOUT_S);
            try (ResultSet rs = st.executeQuery(sql)) {
                rs.next();
                long count = rs.getLong(1);
                long ms = System.currentTimeMillis() - t0;
                return new ProbeResult(true, ms,
                        "旁路 SELECT 在 " + ms + "ms 内返回（COUNT(*)=" + count
                                + "）；该窗口内未复现后续查询被阻塞");
            }
        } catch (SQLException e) {
            long ms = System.currentTimeMillis() - t0;
            // 语句级超时/连接被取消都意味着探针在窗口内没拿到 MDL —— 即被 DDL 队列堵住
            return new ProbeResult(false, ms,
                    "旁路 SELECT 在 " + PROBE_QUERY_TIMEOUT_S + "s 语句超时内未返回（实测等待 " + ms
                            + "ms）：errno=" + e.getErrorCode() + " " + e.getMessage()
                            + "；证实 DDL 排队期间队列后面的普通查询被阻塞");
        }
    }

    /** 纯函数：生成报告结论文字（单测覆盖超时/未超时/探针阻塞三种分支）。 */
    static String conclude(int timeoutS, long waitedMs, boolean lockWaitTimeout, Integer errno,
                           int peakPending, boolean probeCompleted, Long probeObservedMs,
                           String probeOutcome) {
        StringBuilder sb = new StringBuilder();
        sb.append("DDL 在克隆实例上等待表级元数据锁（MDL）约 ").append(waitedMs)
                .append("ms（会话 lock_wait_timeout=").append(timeoutS).append("s），");
        if (lockWaitTimeout) {
            // 不写死 SQLSTATE：1205 在普通行锁等待常为 HY000，MDL 超时在 8.0 实测可为 40001，
            // 一律以报告 ddlWait.sqlstate 的真实采集值为准（e2e 实测即 40001）
            sb.append("触发 lock wait timeout（errno=").append(errno)
                    .append("；SQLSTATE 以 ddlWait.sqlstate 实测为准），DDL 未执行、表结构未变更。");
        } else {
            sb.append("未触发 1205 超时（errno=").append(errno)
                    .append("；可能在超时前获得锁或遇到其他错误，需以原始 message 为准）。");
        }
        sb.append(" performance_schema.metadata_locks 采样到 PENDING MDL 请求峰值 ")
                .append(peakPending).append("。");
        if (!probeCompleted) {
            sb.append(" 队列影响：DDL 的排他 MDL 请求排队期间，同一表上后到的共享 MDL 请求不能越过它授权，")
                    .append("队列后面的普通查询会被一并阻塞；旁路探针实测：").append(probeOutcome);
        } else {
            sb.append(" 旁路探针在 ").append(probeObservedMs)
                    .append("ms 内返回，本次窗口未实测到后续查询阻塞（机制上排他请求等待期间仍会阻塞新到请求，")
                    .append("以 DDL 等待与 PENDING 采样为准）。");
        }
        sb.append(" 本场景仅单 DDL + 单探针，未引入 sysbench/QPS 负载（属下一阶段 VS-3）。");
        return sb.toString();
    }

    private static void assertIdentifier(String s, String label) {
        if (s == null || s.isBlank() || !s.matches("[A-Za-z0-9_$一-龥]+")) {
            throw new IllegalArgumentException("非法" + label + "标识符: " + s);
        }
    }

    private record ProbeResult(boolean completed, Long observedMs, String outcome) {}

    /** 一次演练的活动资源上下文。 */
    public static final class Active {
        final String schema;
        final String table;
        final int lockWaitTimeoutS;
        final List<MdlEvidence.Sample> samples = Collections.synchronizedList(new ArrayList<>());

        volatile long ddlStartEpochMs = System.currentTimeMillis();
        Connection holder;
        Connection monitor;
        String jdbcUrl;
        String user;
        String password;
        long holderThreadId;
        String holdSql;
        Long trxAgeSecondsAtDdl;
        LongTransactionPrecheck.Snapshot precheckSnapshot;

        ScheduledExecutorService sampler;
        ScheduledFuture<?> samplerFuture;
        java.util.concurrent.ExecutorService probeExec;
        Future<ProbeResult> probeFuture;
        volatile long ddlStartNanos;

        Active(String schema, String table, int lockWaitTimeoutS) {
            this.schema = schema;
            this.table = table;
            this.lockWaitTimeoutS = lockWaitTimeoutS;
        }

        public LongTransactionPrecheck.Snapshot precheckSnapshot() {
            return precheckSnapshot;
        }
    }
}
