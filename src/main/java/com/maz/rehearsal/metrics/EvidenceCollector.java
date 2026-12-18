package com.maz.rehearsal.metrics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 从 performance_schema / information_schema / SHOW 采集 H1/H4/binlog 证据（规格 §5 S4）。
 * 所有查询都在执行连接上完成；采集失败不抛断主流程，返回空证据并由判定层落 UNKNOWN。
 */
@Component
public class EvidenceCollector {

    private static final Logger log = LoggerFactory.getLogger(EvidenceCollector.class);

    /** 执行前一次性打开 stage 采集开关（消费者必须在语句执行前启用，实验 §4.3）。 */
    public void enableInstruments(Connection conn) {
        execQuietly(conn, "UPDATE performance_schema.setup_consumers SET ENABLED='YES' "
                + "WHERE NAME IN ('events_stages_current','events_stages_history','events_stages_history_long')");
        execQuietly(conn, "UPDATE performance_schema.setup_instruments SET ENABLED='YES', TIMED='YES' "
                + "WHERE NAME LIKE 'stage/%'");
    }

    public long currentThreadId(Connection conn) throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT THREAD_ID FROM performance_schema.threads WHERE PROCESSLIST_ID = CONNECTION_ID()")) {
            return rs.next() ? rs.getLong(1) : -1L;
        }
    }

    /**
     * 本连接线程当前最大 EVENT_ID。游标必须带 THREAD_ID：EVENT_ID 只承诺在线程内单调，
     * 跨线程取全局 MAX 会让游标错位，把探测阶梯/证据查询的通用 stage 混进目标语句证据。
     */
    public long maxStageEventId(Connection conn, long threadId) {
        String sql = "SELECT COALESCE(MAX(EVENT_ID),0) "
                + "FROM performance_schema.events_stages_history_long WHERE THREAD_ID=?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, threadId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            log.warn("读取 stage 基线 EVENT_ID 失败 threadId={}: {}", threadId, e.getMessage());
            return 0L;
        }
    }

    /** stage 行（EVENT_ID 在线程内单调，供与旁路轮询序列按 ID 去重合并）。 */
    public record StageEventRow(long eventId, String name) {}

    /**
     * 读取本连接线程在 sinceEventId 之后、且属于 DDL 重建证据白名单的 stage 名（按 EVENT_ID 排序）。
     * 过滤 starting/checking permissions/Opening tables/statistics/cleaning up 等通用生命周期噪声
     * （规格 §4 示例只保留 altering / commit-to-engine 与 H4 关键标记）。
     * 白名单不得删掉 RebuildJudge 依赖的 copy to tmp table、log apply table/index、innodb/alter table。
     */
    public List<String> stagesSince(Connection conn, long threadId, long sinceEventId) {
        List<String> names = new ArrayList<>();
        for (StageEventRow row : stageRowsSince(conn, threadId, sinceEventId)) {
            names.add(row.name());
        }
        return names;
    }

    /**
     * 事后从 events_stages_history_long 读取白名单 stage（带 EVENT_ID）。
     * 负载下该全局环可能已被冲掉而返回空——调用方必须已用
     * {@link StageEvidenceWatcher} 在 DDL 期间实时累积，本方法只作无负载路径/重叠补充。
     */
    public List<StageEventRow> stageRowsSince(Connection conn, long threadId, long sinceEventId) {
        List<StageEventRow> rows = new ArrayList<>();
        String sql = "SELECT EVENT_ID, EVENT_NAME FROM performance_schema.events_stages_history_long "
                + "WHERE THREAD_ID=? AND EVENT_ID>? ORDER BY EVENT_ID";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, threadId);
            ps.setLong(2, sinceEventId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long eventId = rs.getLong(1);
                    String name = rs.getString(2);
                    if (isDdlEvidenceStage(name)) {
                        rows.add(new StageEventRow(eventId, name));
                    }
                }
            }
        } catch (SQLException e) {
            log.warn("读取 stage 序列失败: {}", e.getMessage());
        }
        return rows;
    }

    /**
     * H4/AC-2 stage 白名单：
     * COPY 路径的 {@code stage/sql/copy to tmp table}；INPLACE 重建的
     * {@code stage/innodb/alter table ...}（含 log apply table/index）；
     * 以及 SQL 层两个 alter 主阶段（规格 §4 示例）。其余通用 stage 不进报告与判定证据。
     */
    static boolean isDdlEvidenceStage(String name) {
        if (name == null) {
            return false;
        }
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.contains("copy to tmp table")
                || n.startsWith("stage/innodb/alter table")
                || n.equals("stage/sql/altering table")
                || n.equals("stage/sql/committing alter table to storage engine");
    }

    /** H1：查全基表行 + 所有分区行（#p# 已覆盖 #sp# 子分区命名），并取分区数做完整性校验。 */
    public H1TableIdAggregator.Aggregated tableIds(Connection conn, String schema, String table) {
        String baseName = schema + "/" + table;
        String likePattern = escapeLike(baseName) + "#p#%";
        List<H1TableIdAggregator.IdRow> rows = new ArrayList<>();
        String sql = "SELECT NAME, TABLE_ID FROM information_schema.INNODB_TABLES "
                + "WHERE NAME = ? OR NAME LIKE ? ESCAPE '!'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, baseName);
            ps.setString(2, likePattern);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new H1TableIdAggregator.IdRow(rs.getString(1), rs.getString(2)));
                }
            }
        } catch (SQLException e) {
            log.warn("查询 INNODB_TABLES 失败 {}.{}: {}", schema, table, e.getMessage());
            return null;
        }

        int partitionCount = 0;
        String psql = "SELECT COUNT(*) FROM information_schema.PARTITIONS "
                + "WHERE TABLE_SCHEMA=? AND TABLE_NAME=? AND PARTITION_NAME IS NOT NULL";
        try (PreparedStatement ps = conn.prepareStatement(psql)) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    partitionCount = rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            log.warn("查询 PARTITIONS 失败 {}.{}: {}", schema, table, e.getMessage());
            // 分区数未知时无法证明完整性：若只查到 1 行且名字精确匹配，按非分区处理；否则保守不完整
            if (rows.size() == 1 && baseName.equals(rows.get(0).name())) {
                partitionCount = 0;
            } else {
                return H1TableIdAggregator.aggregate(rows, rows.size() + 1);
            }
        }
        return H1TableIdAggregator.aggregate(rows, partitionCount);
    }

    /** 8.4 用 SHOW BINARY LOG STATUS，8.0 回退 SHOW MASTER STATUS（实验环境为 8.0.46）。 */
    public BinlogPosition binlogPosition(Connection conn) {
        BinlogPosition p = showStatus(conn, "SHOW BINARY LOG STATUS", "BINARY_LOG");
        return p != null ? p : showStatus(conn, "SHOW MASTER STATUS", "MASTER");
    }

    private BinlogPosition showStatus(Connection conn, String sql, String source) {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            if (rs.next()) {
                return new BinlogPosition(rs.getString("File"), rs.getLong("Position"), source);
            }
        } catch (SQLException e) {
            log.debug("{} 不可用: {}", sql, e.getMessage());
        }
        return null;
    }

    private static String escapeLike(String s) {
        return s.replace("!", "!!").replace("_", "!_").replace("%", "!%");
    }

    private static void execQuietly(Connection conn, String sql) {
        try (Statement st = conn.createStatement()) {
            st.execute(sql);
        } catch (SQLException e) {
            log.debug("evidence setup ignored [{}]: {}", sql, e.getMessage());
        }
    }
}
