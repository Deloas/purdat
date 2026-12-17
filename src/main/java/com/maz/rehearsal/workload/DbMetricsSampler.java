package com.maz.rehearsal.workload;

import com.maz.rehearsal.clone.CloneHandle;
import com.maz.rehearsal.clone.PhysicalCloneProvisioner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 测量期服务端 1s 采样器（独立 JDBC 连接，与 sysbench 客户端视角互补）。
 *
 * <p>差分计算：QPS = Δ(Com_select+Com_insert+Com_update+Com_delete+Com_replace)/Δt；
 * TPS = Δ(Com_commit+Com_rollback)/Δt（sysbench oltp_read_write 走 autocommit 语句 + 显式事务，
 * 以 Com_* 为准可避免把采样器自己的 SHOW/SELECT 计入 Questions）。
 * 同时采 Threads_connected/Threads_running、MDL PENDING 队列长度、
 * performance_schema.data_lock_waits 锁等待堆积。
 *
 * <p>采样器自身的 MDL/锁查询是 Com_select，约 2 次/秒，对 QPS 分母有 ≤2 的已知微污染，
 * 在报告 caveats 中如实说明；采样失败的点位保留时间轴但指标为 null，禁止补零。
 */
public class DbMetricsSampler implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DbMetricsSampler.class);

    /** 单个采样点；任一采集子查询失败时对应字段为 null。 */
    public record Point(long offsetMs, Double qps, Double tps,
                        Integer threadsConnected, Integer threadsRunning,
                        Integer mdlPending, Integer lockWaits, boolean complete) {}

    private static final List<String> STATUS_VARS = List.of(
            "Com_select", "Com_insert", "Com_update", "Com_delete", "Com_replace",
            "Com_commit", "Com_rollback", "Threads_connected", "Threads_running");

    private final CloneHandle handle;
    private final String schema;
    private final String table;
    private final long intervalMs;
    private final long startEpochMs;
    private final List<Point> points = Collections.synchronizedList(new ArrayList<>());
    private final ScheduledExecutorService scheduler;

    private Connection conn;
    private long prevEpochMs;
    private long prevSelect;
    private long prevInsert;
    private long prevUpdate;
    private long prevDelete;
    private long prevReplace;
    private long prevCommit;
    private long prevRollback;
    private boolean initialized;

    private DbMetricsSampler(CloneHandle handle, String schema, String table, long intervalMs)
            throws SQLException {
        this.handle = handle;
        this.schema = schema;
        this.table = table;
        this.intervalMs = intervalMs;
        this.startEpochMs = System.currentTimeMillis();
        this.prevEpochMs = startEpochMs;
        this.conn = PhysicalCloneProvisioner.openJdbc(handle);
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "db-metrics-sampler-" + handle.runCode());
            t.setDaemon(true);
            return t;
        });
    }

    /** 建立连接并启动固定频率采样；首个 tick 只建差分基线，不产生速率点。 */
    public static DbMetricsSampler start(CloneHandle handle, String schema, String table,
                                         int intervalSeconds) throws SQLException {
        DbMetricsSampler s = new DbMetricsSampler(handle, schema, table,
                Math.max(200L, intervalSeconds * 1000L));
        s.scheduler.scheduleAtFixedRate(s::safeTick, s.intervalMs, s.intervalMs, TimeUnit.MILLISECONDS);
        return s;
    }

    public long startEpochMs() {
        return startEpochMs;
    }

    /** 相对采样起点的偏移毫秒（DDL 窗口对齐用同一时钟）。 */
    public long offsetNow() {
        return System.currentTimeMillis() - startEpochMs;
    }

    public List<Point> points() {
        synchronized (points) {
            return List.copyOf(points);
        }
    }

    private void safeTick() {
        try {
            tick();
        } catch (Exception e) {
            log.warn("[{}] 指标采样 tick 失败（该点作废，不补零）: {}", handle.runCode(), e.getMessage());
            points.add(new Point(offsetNow(), null, null, null, null, null, null, false));
        }
    }

    private void tick() throws SQLException {
        long now = System.currentTimeMillis();
        Map<String, Long> status = fetchGlobalStatus();

        long select = status.getOrDefault("Com_select", 0L);
        long insert = status.getOrDefault("Com_insert", 0L);
        long update = status.getOrDefault("Com_update", 0L);
        long delete = status.getOrDefault("Com_delete", 0L);
        long replace = status.getOrDefault("Com_replace", 0L);
        long commit = status.getOrDefault("Com_commit", 0L);
        long rollback = status.getOrDefault("Com_rollback", 0L);
        Integer threadsConnected = status.get("Threads_connected") == null
                ? null : status.get("Threads_connected").intValue();
        Integer threadsRunning = status.get("Threads_running") == null
                ? null : status.get("Threads_running").intValue();

        Double qps = null;
        Double tps = null;
        if (initialized) {
            double dtSec = Math.max(0.001d, (now - prevEpochMs) / 1000.0d);
            long qDelta = (select - prevSelect) + (insert - prevInsert) + (update - prevUpdate)
                    + (delete - prevDelete) + (replace - prevReplace);
            long tDelta = (commit - prevCommit) + (rollback - prevRollback);
            // 计数器在实例生命周期内单调递增；若实例重启/FLUSH 导致回退，作废该点速率而不是给负值
            if (qDelta >= 0) {
                qps = qDelta / dtSec;
            }
            if (tDelta >= 0) {
                tps = tDelta / dtSec;
            }
        }
        prevSelect = select;
        prevInsert = insert;
        prevUpdate = update;
        prevDelete = delete;
        prevReplace = replace;
        prevCommit = commit;
        prevRollback = rollback;
        prevEpochMs = now;
        initialized = true;

        Integer mdlPending = fetchMdlPending();
        Integer lockWaits = fetchLockWaits();
        boolean complete = qps != null && tps != null && threadsConnected != null
                && threadsRunning != null && mdlPending != null && lockWaits != null;
        points.add(new Point(now - startEpochMs, qps, tps, threadsConnected, threadsRunning,
                mdlPending, lockWaits, complete));
    }

    private Map<String, Long> fetchGlobalStatus() throws SQLException {
        // 实测 MySQL 8.0.46：performance_schema.global_status 只暴露 Threads_* 等少量变量，
        // 不含 Com_select/Com_commit 等传统计数器（全表 Com_% 仅 1 行），
        // 且 information_schema.global_status 在 8.0 已移除（ERROR 1109）。
        // 因此差分计数器必须走 SHOW GLOBAL STATUS。STATUS_VARS 是代码内白名单常量，无注入面。
        String inList = STATUS_VARS.stream().map(v -> "'" + v + "'")
                .collect(java.util.stream.Collectors.joining(","));
        String sql = "SHOW GLOBAL STATUS WHERE Variable_name IN (" + inList + ")";
        Map<String, Long> out = new java.util.HashMap<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                String name = rs.getString(1);
                if (!STATUS_VARS.contains(name)) {
                    continue;
                }
                try {
                    out.put(name, Long.parseLong(rs.getString(2)));
                } catch (NumberFormatException ignored) {
                    // 非数字状态值不在本采样列表，忽略
                }
            }
        }
        return out;
    }

    /** 与 MdlLockScenario 同口径：目标表上 LOCK_STATUS='PENDING' 的 MDL 请求数（排队峰值）。 */
    private Integer fetchMdlPending() throws SQLException {
        String sql = "SELECT COUNT(*) FROM performance_schema.metadata_locks m "
                + "WHERE m.OBJECT_SCHEMA = ? AND m.OBJECT_NAME = ? "
                + "AND m.OBJECT_TYPE = 'TABLE' AND m.LOCK_STATUS = 'PENDING'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : null;
            }
        }
    }

    /** 实时行/MDL 锁等待堆积（performance_schema.data_lock_waits；8.0 默认开启）。 */
    private Integer fetchLockWaits() {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) FROM performance_schema.data_lock_waits")) {
            return rs.next() ? rs.getInt(1) : null;
        } catch (SQLException e) {
            // 某些小版本/权限下 data_lock_waits 不可用：降级 innodb_trx 当前锁等待数
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT COUNT(*) FROM information_schema.innodb_trx "
                                 + "WHERE trx_state = 'LOCK WAIT'")) {
                return rs.next() ? rs.getInt(1) : null;
            } catch (SQLException e2) {
                log.warn("[{}] 锁等待堆积采集失败: {} / {}", handle.runCode(),
                        e.getMessage(), e2.getMessage());
                return null;
            }
        }
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
        if (conn != null) {
            try {
                conn.close();
            } catch (SQLException ignored) {
                // 关闭失败不影响报告
            }
        }
    }
}
