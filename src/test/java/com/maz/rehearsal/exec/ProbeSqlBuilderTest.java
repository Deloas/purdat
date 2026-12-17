package com.maz.rehearsal.exec;

import com.maz.rehearsal.common.model.DbObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * H3：探测阶梯 SQL 构造。INSTANT 探测禁止带 LOCK（否则 1221 是构造错误而非 INSTANT 不支持）。
 */
class ProbeSqlBuilderTest {

    @Test
    void instantClauseHasAlgorithmButNoLock() {
        String clause = ProbeSqlBuilder.clause(ProbeSqlBuilder.Level.INSTANT);
        assertEquals("ALGORITHM=INSTANT", clause);
        assertFalse(clause.contains("LOCK"));
    }

    @Test
    void inplaceNoneClauseHasLockNone() {
        assertEquals("ALGORITHM=INPLACE, LOCK=NONE",
                ProbeSqlBuilder.clause(ProbeSqlBuilder.Level.INPLACE_NONE));
        assertEquals("ALGORITHM=INPLACE, LOCK=SHARED",
                ProbeSqlBuilder.clause(ProbeSqlBuilder.Level.INPLACE_SHARED));
    }

    @Test
    void copyClauseHasNoLock() {
        assertEquals("ALGORITHM=COPY", ProbeSqlBuilder.clause(ProbeSqlBuilder.Level.COPY));
    }

    @Test
    void rewritesTargetToShadowTableAndAppendsClause() {
        String raw = "ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web'";
        String sql = ProbeSqlBuilder.build(raw, new DbObject(null, "orders"),
                "_probe_1_instant", ProbeSqlBuilder.Level.INSTANT);

        assertTrue(sql.startsWith("ALTER TABLE _probe_1_instant ADD COLUMN channel"), sql);
        assertTrue(sql.endsWith(", ALGORITHM=INSTANT"), sql);
        assertFalse(sql.contains("LOCK"), "INSTANT 探测不能带 LOCK: " + sql);
        assertFalse(sql.matches("(?s).*\\borders\\b.*"), "原表名必须被影子表替换: " + sql);
    }

    @Test
    void rewritesSchemaQualifiedTargetKeepingSchema() {
        String raw = "ALTER TABLE exp3.orders ADD COLUMN c INT";
        String sql = ProbeSqlBuilder.build(raw, new DbObject("exp3", "orders"),
                "_probe_2_copy", ProbeSqlBuilder.Level.COPY);
        assertTrue(sql.contains("ALTER TABLE exp3._probe_2_copy ADD COLUMN c INT"), sql);
        assertTrue(sql.endsWith(", ALGORITHM=COPY"));
    }

    @Test
    void stripsTrailingSemicolonBeforeAppendingClause() {
        String sql = ProbeSqlBuilder.build("ALTER TABLE orders ADD COLUMN c INT;",
                new DbObject(null, "orders"), "_p", ProbeSqlBuilder.Level.INPLACE_NONE);
        assertFalse(sql.contains(";,"), sql);
        assertTrue(sql.endsWith(", ALGORITHM=INPLACE, LOCK=NONE"), sql);
    }
}
