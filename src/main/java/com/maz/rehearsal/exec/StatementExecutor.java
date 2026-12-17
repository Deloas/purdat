package com.maz.rehearsal.exec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 逐条执行器（规格 §1 exec / §5 S4）。
 * - 不用 allowMultiQueries，一条一次 execute；
 * - 客户端墙钟包住 execute()，不用 performance_schema 语句计时；
 * - 会话 lock_wait_timeout 刻意调短；
 * - 异常不抛出，转成 FAILED 结果，由编排层执行首败即停。
 */
@Component
public class StatementExecutor {

    private static final Logger log = LoggerFactory.getLogger(StatementExecutor.class);

    public StatementOutcome execute(Connection conn, String sql, int lockWaitTimeoutS) {
        long t0 = System.nanoTime();
        try (Statement st = conn.createStatement()) {
            st.execute("SET SESSION lock_wait_timeout=" + lockWaitTimeoutS);
            boolean hasResultSet = st.execute(sql);
            long ms = elapsedMs(t0);
            long updateCount = hasResultSet ? 0 : safeUpdateCount(st);
            return StatementOutcome.applied(ms, updateCount);
        } catch (SQLException e) {
            long ms = elapsedMs(t0);
            log.info("语句失败 errno={} sqlState={} msg={}", e.getErrorCode(), e.getSQLState(), e.getMessage());
            return StatementOutcome.failed(ms, e.getErrorCode(), e.getSQLState(), e.getMessage());
        }
    }

    /** 执行会话的受控 sql_mode（只认 ChangeSet 受控值，忽略脚本内 SET sql_mode）。 */
    public void applySessionSqlMode(Connection conn, String sqlMode) throws SQLException {
        if (sqlMode == null || sqlMode.isBlank()) {
            return;
        }
        // 白名单字符校验，sql_mode 只允许 [A-Z_,] 与空白，杜绝注入
        if (!sqlMode.matches("[A-Za-z0-9_,\\s-]+")) {
            throw new SQLException("非法 sql_mode 受控值: " + sqlMode);
        }
        try (Statement st = conn.createStatement()) {
            st.execute("SET SESSION sql_mode='" + sqlMode.replace("'", "") + "'");
        }
    }

    private static long safeUpdateCount(Statement st) {
        try {
            return st.getUpdateCount();
        } catch (SQLException e) {
            return 0;
        }
    }

    private static long elapsedMs(long startNano) {
        return Math.max(0L, (System.nanoTime() - startNano) / 1_000_000L);
    }
}
