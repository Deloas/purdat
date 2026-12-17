package com.maz.rehearsal.exec;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * H2：1845/1846 不能只按 errno 判定，必须解析逐字 message 的 Reason/Try/LOCK/ALGORITHM。
 * 文案取自《实验记录-DDL重建判定与外推可靠性.md》§失效2（145-146 行）与 159 行。
 */
class MySqlErrorMessageParserTest {

    private final MySqlErrorMessageParser parser = new MySqlErrorMessageParser();

    @Test
    void error1845InstantRejectedIsAnAlgorithmProblem() {
        // 实验文档 145 行逐字
        String raw = "ALGORITHM=INSTANT is not supported for this operation. Try ALGORITHM=COPY/INPLACE.";
        MySqlErrorEvidence e = parser.parse(1845, "HY000", raw);

        assertEquals(1845, e.errno());
        assertEquals("INSTANT", e.algorithmClause());
        assertTrue(e.algorithmProblem(), "1845 + ALGORITHM=... not supported 必须识别为算法问题");
        assertFalse(e.lockProblem());
        assertTrue(e.tryHint().contains("COPY/INPLACE"));
    }

    @Test
    void error1846FulltextIsLockProblemNotAlgorithmProblem() {
        // 实验文档 146 行逐字：朴素按 errno 会误判成「INPLACE 不支持」
        String raw = "LOCK=NONE is not supported. Reason: Fulltext index creation requires a lock. "
                + "Try LOCK=SHARED.";
        MySqlErrorEvidence e = parser.parse(1846, "HY000", raw);

        assertEquals(1846, e.errno());
        assertEquals("NONE", e.lockClause());
        assertTrue(e.lockProblem(), "FULLTEXT 场景必须识别为 LOCK 组合问题");
        assertFalse(e.algorithmProblem(), "文案没有 ALGORITHM 被拒，不能误报算法问题");
        assertTrue(e.reason().contains("Fulltext index creation requires a lock"));
        assertTrue(e.tryHint().contains("LOCK=SHARED"));
    }

    @Test
    void error1846CannotChangeColumnTypeIsAlgorithmProblem() {
        // 实验文档 159 行：MODIFY 改类型 INPLACE 被拒，Reason 为 Cannot change column type INPLACE
        String raw = "ALGORITHM=INPLACE is not supported. Reason: Cannot change column type INPLACE. "
                + "Try ALGORITHM=COPY.";
        MySqlErrorEvidence e = parser.parse(1846, "HY000", raw);

        assertTrue(e.algorithmProblem());
        assertFalse(e.lockProblem());
        assertEquals("INPLACE", e.algorithmClause());
        assertTrue(e.reason().contains("Cannot change column type INPLACE"));
        assertTrue(e.tryHint().contains("ALGORITHM=COPY"));
    }

    @Test
    void plain1060DuplicateColumnHasNoReasonOrHints() {
        MySqlErrorEvidence e = parser.parse(1060, "42S21", "Duplicate column name 'channel'");
        assertEquals(1060, e.errno());
        assertEquals("42S21", e.sqlState());
        assertEquals("Duplicate column name 'channel'", e.rawMessage());
        assertFalse(e.lockProblem());
        assertFalse(e.algorithmProblem());
    }

    @Test
    void nullMessageDoesNotThrow() {
        MySqlErrorEvidence e = assertDoesNotThrow(() -> parser.parse(null, null, null));
        assertFalse(e.lockProblem());
        assertFalse(e.algorithmProblem());
        assertEquals("", e.rawMessage());
    }
}
