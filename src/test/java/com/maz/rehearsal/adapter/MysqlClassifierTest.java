package com.maz.rehearsal.adapter;

import com.maz.rehearsal.common.model.DdlType;
import com.maz.rehearsal.common.model.ParseIssue;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 固定 AC-1 批次三条 SQL 的分类，以及规格 §8.3 的 SET sql_mode 忽略规则。
 */
class MysqlClassifierTest {

    private final MysqlClassifier classifier = new MysqlClassifier();

    @Test
    void fixedBatchClassifiesAsTwoAddColumnAndOneCreateTable() {
        String addColumn = "ALTER TABLE orders ADD COLUMN channel VARCHAR(32) NOT NULL DEFAULT 'web'";

        Classification first = classifier.classify(addColumn);
        assertEquals(DdlType.ALTER_ADD_COLUMN, first.kind());
        assertEquals("orders", first.object().name());
        assertNull(first.object().schema());
        assertTrue(first.executable());

        Classification second = classifier.classify(addColumn);
        assertEquals(DdlType.ALTER_ADD_COLUMN, second.kind());
        assertEquals("orders", second.object().name());

        Classification third = classifier.classify("CREATE TABLE slice_should_skip (id INT PRIMARY KEY)");
        assertEquals(DdlType.CREATE_TABLE, third.kind());
        assertEquals("slice_should_skip", third.object().name());
        assertTrue(third.executable());
    }

    @Test
    void schemaQualifiedAlterKeepsSchema() {
        Classification c = classifier.classify("ALTER TABLE exp3.orders ADD COLUMN c INT");
        assertEquals(DdlType.ALTER_ADD_COLUMN, c.kind());
        assertEquals("exp3", c.object().schema());
        assertEquals("orders", c.object().name());
    }

    @Test
    void setSqlModeIsNonDdlAndEmitsIgnoredIssue() {
        Classification c = classifier.classify("SET sql_mode='ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES'");
        assertEquals(DdlType.NON_DDL, c.kind());
        assertFalse(c.executable());
        assertTrue(c.issues().stream().map(ParseIssue::code).anyMatch("SQL_MODE_IGNORED"::equals));
    }

    @Test
    void transactionControlStatementsMarkedButNotExecutable() {
        Classification begin = classifier.classify("START TRANSACTION");
        assertEquals(DdlType.NON_DDL, begin.kind());
        assertTrue(begin.transactionControl());
        assertFalse(begin.executable());

        Classification commit = classifier.classify("COMMIT");
        assertTrue(commit.transactionControl());
    }

    @Test
    void otherAlterSubTypesClassified() {
        assertEquals(DdlType.ALTER_ADD_INDEX,
                classifier.classify("ALTER TABLE orders ADD INDEX idx_ch (channel)").kind());
        assertEquals(DdlType.ALTER_DROP_COLUMN,
                classifier.classify("ALTER TABLE orders DROP COLUMN channel").kind());
        assertEquals(DdlType.ALTER_MODIFY_COLUMN,
                classifier.classify("ALTER TABLE orders MODIFY COLUMN amount BIGINT").kind());
    }
}
