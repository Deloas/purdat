package com.maz.rehearsal.exec;

import com.maz.rehearsal.common.model.DbObject;
import com.maz.rehearsal.common.model.DdlType;
import com.maz.rehearsal.common.model.StatementDraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * H3 探测阶梯执行器（实验 §4.7）：在 {@code _probe_<seq>_<level>} 影子表上依次跑
 * INSTANT（不带 LOCK）→ INPLACE,LOCK=NONE → 若 H2 解析提示 LOCK=SHARED 则补 SHARED → COPY。
 * 每个级别使用从原始结构模板 CREATE LIKE 出的全新影子表，级别间互不污染。
 * 探测失败是证据不是异常；只有影子表基础设施失败才上抛。
 */
@Component
public class ProbeLadder {

    private static final Logger log = LoggerFactory.getLogger(ProbeLadder.class);
    private static final Set<String> PROBEABLE = Set.of(
            DdlType.ALTER_ADD_COLUMN, DdlType.ALTER_DROP_COLUMN, DdlType.ALTER_MODIFY_COLUMN,
            DdlType.ALTER_CHANGE_COLUMN, DdlType.ALTER_RENAME_COLUMN, DdlType.ALTER_COLUMN_DEFAULT,
            DdlType.ALTER_ADD_INDEX, DdlType.ALTER_DROP_INDEX, DdlType.ALTER_ENGINE,
            DdlType.ALTER_OTHER);

    private final StatementExecutor executor;
    private final MySqlErrorMessageParser errorParser;

    public ProbeLadder(StatementExecutor executor, MySqlErrorMessageParser errorParser) {
        this.executor = executor;
        this.errorParser = errorParser;
    }

    public ProbeLadderResult run(Connection conn, StatementDraft stmt, String resolvedSchema) {
        if (stmt == null || stmt.object() == null || !PROBEABLE.contains(stmt.kind())) {
            return ProbeLadderResult.notApplicable();
        }
        DbObject obj = stmt.object();
        String schema = (obj.schema() == null || obj.schema().isBlank()) ? resolvedSchema : obj.schema();
        String table = obj.name();
        String template = "_probe_tpl_" + stmt.seq();
        List<ProbeResult> attempts = new ArrayList<>();

        try {
            try {
                execDdl(conn, "DROP TABLE IF EXISTS `" + schema + "`.`" + template + "`");
                execDdl(conn, "CREATE TABLE `" + schema + "`.`" + template
                        + "` LIKE `" + schema + "`.`" + table + "`");
            } catch (SQLException e) {
                // 模板表是探测基础设施：建不出来属于环境失败，不是「算法不支持」证据
                throw new com.maz.rehearsal.clone.CloneProvisioner.CloneException(
                        "PROBE_SETUP_FAILED", "探测模板表创建失败: " + e.getMessage(), e);
            }

            // 1) INSTANT：禁止带 LOCK（H3/1221）
            ProbeResult instant = runLevel(conn, stmt, schema, table, template, ProbeSqlBuilder.Level.INSTANT);
            attempts.add(instant);

            // 2) INPLACE + LOCK=NONE
            ProbeResult inplaceNone = runLevel(conn, stmt, schema, table, template,
                    ProbeSqlBuilder.Level.INPLACE_NONE);
            attempts.add(inplaceNone);

            // 3) H2 驱动：1845 文案提示 Try LOCK=SHARED 时补一枪
            MySqlErrorEvidence ev = inplaceNone.errorEvidence();
            if (!inplaceNone.supported() && ev != null && ev.lockProblem()
                    && ev.tryHint() != null && ev.tryHint().toUpperCase().contains("LOCK=SHARED")) {
                attempts.add(runLevel(conn, stmt, schema, table, template,
                        ProbeSqlBuilder.Level.INPLACE_SHARED));
            }

            // 4) COPY
            attempts.add(runLevel(conn, stmt, schema, table, template, ProbeSqlBuilder.Level.COPY));

            Boolean instantSupported = instant.supported();
            return new ProbeLadderResult(true, instantSupported, attempts);
        } finally {
            // 清理本语句全部探测影子与模板（失败也清）
            for (ProbeSqlBuilder.Level lv : ProbeSqlBuilder.Level.values()) {
                String shadow = shadowName(stmt.seq(), lv);
                quietDrop(conn, schema, shadow);
            }
            quietDrop(conn, schema, template);
        }
    }

    private ProbeResult runLevel(Connection conn, StatementDraft stmt, String schema, String table,
                                 String template, ProbeSqlBuilder.Level level) {
        String shadow = shadowName(stmt.seq(), level);
        try {
            execDdl(conn, "DROP TABLE IF EXISTS `" + schema + "`.`" + shadow + "`");
            execDdl(conn, "CREATE TABLE `" + schema + "`.`" + shadow
                    + "` LIKE `" + schema + "`.`" + template + "`");
        } catch (SQLException e) {
            // 影子基础设施失败：构造一个失败结果，不伪装成算法不支持
            return new ProbeResult(level.name(), level.algorithm, level.lock, null,
                    "FAILED", e.getErrorCode(), e.getSQLState(), e.getMessage(),
                    errorParser.parse(e.getErrorCode(), e.getSQLState(), e.getMessage()),
                    0, false);
        }

        String probeSql = ProbeSqlBuilder.build(stmt.rawSql(),
                new DbObject(schema, table), shadow, level);
        StatementOutcome o = executor.execute(conn, probeSql, 5);
        MySqlErrorEvidence evidence = o.applied() ? null
                : errorParser.parse(o.errno(), o.sqlState(), o.messageRaw());
        boolean constructionError = !o.applied() && o.errno() != null && o.errno() == 1221;
        if (constructionError) {
            log.error("探测 SQL 构造错误 errno=1221（不应出现）: {}", probeSql);
        }
        return new ProbeResult(level.name(), level.algorithm, level.lock, probeSql,
                o.status(), o.errno(), o.sqlState(), o.messageRaw(), evidence,
                o.elapsedClientMs(), constructionError);
    }

    private static String shadowName(int seq, ProbeSqlBuilder.Level level) {
        return "_probe_" + seq + "_" + level.name().toLowerCase();
    }

    private static void execDdl(Connection conn, String sql) throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.execute(sql);
        }
    }

    private static void quietDrop(Connection conn, String schema, String table) {
        try (Statement st = conn.createStatement()) {
            st.execute("DROP TABLE IF EXISTS `" + schema + "`.`" + table + "`");
        } catch (SQLException ignored) {
            // 清理尽力而为
        }
    }
}
