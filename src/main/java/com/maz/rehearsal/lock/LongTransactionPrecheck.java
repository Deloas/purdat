package com.maz.rehearsal.lock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 执行前长事务预检（VS-2）：扫描 information_schema.innodb_trx，
 * 找出持续时间 >= 阈值的未提交事务。长事务持有的 MDL/行锁会让 DDL 排队，
 * 且 DDL 的排他 MDL 请求会反过来堵住队列后面的普通查询。
 *
 * <p>判定与执行解耦：{@link #evaluate} 是纯函数，单测直接覆盖
 * CLEAN / WARN / BLOCKED / SCENARIO / UNAVAILABLE 五种状态。
 */
@Component
public class LongTransactionPrecheck {

    private static final Logger log = LoggerFactory.getLogger(LongTransactionPrecheck.class);

    public static final String CLEAN = "CLEAN";
    public static final String WARN = "WARN";
    public static final String BLOCKED = "BLOCKED";
    /** MDL 演练场景内的预期持有者：命中但属于夹具，不阻断。 */
    public static final String SCENARIO = "SCENARIO";
    /** 预检 SQL 本身失败（权限/视图不可用）：无证据，不冒充干净。 */
    public static final String UNAVAILABLE = "UNAVAILABLE";

    public Snapshot scan(Connection conn, long thresholdSeconds,
                         boolean scenarioInduced, boolean blockWhenHit) {
        List<Row> rows = new ArrayList<>();
        String queryError = null;
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(SQL)) {
            while (rs.next()) {
                rows.add(new Row(
                        rs.getString("trx_id"),
                        rs.getString("trx_mysql_thread_id"),
                        rs.getLong("age_s"),
                        rs.getString("trx_state"),
                        rs.getString("trx_query"),
                        rs.getLong("trx_rows_locked"),
                        rs.getLong("trx_rows_modified")));
            }
        } catch (SQLException e) {
            queryError = "errno=" + e.getErrorCode() + " " + e.getMessage();
            log.warn("[precheck] innodb_trx 扫描失败: {}", queryError);
        }
        Snapshot snapshot = evaluate(rows, thresholdSeconds, scenarioInduced, blockWhenHit, queryError);
        if (snapshot.hit()) {
            log.warn("[precheck] 命中 {} 个长事务（阈值 {}s）状态={}：{}",
                    snapshot.transactions().size(), thresholdSeconds, snapshot.status(),
                    snapshot.warning());
        }
        return snapshot;
    }

    /** 纯判定：rows 为本次 innodb_trx 全量行（age 已由 SQL 算出）。 */
    static Snapshot evaluate(List<Row> rows, long thresholdSeconds,
                             boolean scenarioInduced, boolean blockWhenHit, String queryError) {
        if (queryError != null) {
            return new Snapshot(UNAVAILABLE, thresholdSeconds, false, false, scenarioInduced,
                    "innodb_trx 预检不可用，未取得长事务证据（不判定为干净）: " + queryError,
                    List.of());
        }
        List<Row> longOnes = rows.stream().filter(r -> r.ageSeconds() >= thresholdSeconds).toList();
        if (longOnes.isEmpty()) {
            return new Snapshot(CLEAN, thresholdSeconds, false, false, scenarioInduced,
                    "innodb_trx 无持续 >= " + thresholdSeconds + "s 的事务", List.of());
        }
        String warning = "执行前预检发现 " + longOnes.size() + " 个持续 >= " + thresholdSeconds
                + "s 的未提交事务；其持有的元数据锁会使 DDL 排队，DDL 排他锁请求还会阻塞队列后续查询。";
        if (scenarioInduced) {
            return new Snapshot(SCENARIO, thresholdSeconds, true, false, true,
                    warning + " 当前为显式 MDL_LOCK_WAIT 演练，该长事务为预期夹具，继续执行并采集真实等待证据。",
                    longOnes);
        }
        if (blockWhenHit) {
            return new Snapshot(BLOCKED, thresholdSeconds, true, true, false,
                    warning + " 已按 app.execution.long-trx-block-ddl=true 阻断 DDL；"
                            + "请先确认/提交或 KILL 这些事务后再预演。",
                    longOnes);
        }
        return new Snapshot(WARN, thresholdSeconds, true, false, false,
                warning + " 当前配置为仅警告（long-trx-block-ddl=false），继续执行。", longOnes);
    }

    static final String SQL = """
            SELECT trx_id,
                   trx_mysql_thread_id,
                   TIMESTAMPDIFF(SECOND, trx_started, NOW()) AS age_s,
                   trx_state,
                   COALESCE(trx_query, '') AS trx_query,
                   COALESCE(trx_rows_locked, 0) AS trx_rows_locked,
                   COALESCE(trx_rows_modified, 0) AS trx_rows_modified
            FROM information_schema.innodb_trx
            """;

    public record Row(String trxId, String mysqlThreadId, long ageSeconds, String state,
                      String query, long rowsLocked, long rowsModified) {}

    public record Snapshot(String status, long thresholdSeconds, boolean hit, boolean ddlBlocked,
                           boolean scenarioInduced, String warning, List<Row> transactions) {}
}
