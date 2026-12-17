package com.maz.rehearsal.adapter;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC-7 / 规格 §8.5 必过 fixture：切分状态机的词法边界、DELIMITER、CRLF/BOM 与行号区间。
 */
class SqlScriptSplitterTest {

    private final SqlScriptSplitter splitter = new SqlScriptSplitter();

    @Test
    void semicolonsInsideQuotedStringsAndDoubledQuotesDoNotSplit() {
        String sql = "INSERT INTO t VALUES ('a;b', 'it''s;x');\n"
                + "INSERT INTO t VALUES ('z');";
        List<SplittedStatement> stmts = splitter.split(sql);
        assertEquals(2, stmts.size());
        assertTrue(stmts.get(0).text().contains("'a;b'"));
        assertTrue(stmts.get(0).text().contains("it''s;x"));
        // 终止符 ; 不进入语句文本（与 mysql 协议提交的 SQL 一致）
        assertEquals("INSERT INTO t VALUES ('z')", stmts.get(1).text());
    }

    @Test
    void semicolonInsideBacktickIdentifierDoesNotSplit() {
        List<SplittedStatement> stmts = splitter.split("CREATE TABLE `a;b` (id INT);");
        assertEquals(1, stmts.size());
        assertTrue(stmts.get(0).text().contains("`a;b`"));
    }

    @Test
    void doubleDashWithoutWhitespaceIsNotComment() {
        // MySQL 规则：--x 不是注释，行尾的 ; 仍是终止符
        List<SplittedStatement> stmts = splitter.split("SELECT 1--x;\nSELECT 2;");
        assertEquals(2, stmts.size());
        assertEquals("SELECT 1--x", stmts.get(0).text());
        assertEquals("SELECT 2", stmts.get(1).text());
    }

    @Test
    void doubleDashWithWhitespaceCommentsOutSemicolon() {
        String sql = "SELECT 1 -- x; ignored\nSELECT 2;";
        List<SplittedStatement> stmts = splitter.split(sql);
        assertEquals(1, stmts.size());
        assertTrue(stmts.get(0).text().contains("-- x; ignored"));
        assertTrue(stmts.get(0).text().contains("SELECT 2"));
    }

    @Test
    void hashCommentSemicolonDoesNotSplit() {
        List<SplittedStatement> stmts = splitter.split("SELECT 1 # foo;bar");
        assertEquals(1, stmts.size());
        assertEquals("SELECT 1 # foo;bar", stmts.get(0).text());
    }

    @Test
    void semicolonInsideBlockCommentDoesNotSplit() {
        List<SplittedStatement> stmts = splitter.split("SELECT 1 /* ; not split */");
        assertEquals(1, stmts.size());
        assertTrue(stmts.get(0).text().contains("/* ; not split */"));

        List<SplittedStatement> two = splitter.split("SELECT 1; /* x;y */ SELECT 2;");
        assertEquals(2, two.size());
        assertTrue(two.get(1).text().contains("/* x;y */"));
    }

    @Test
    void conditionalCommentContentParticipatesInSplitting() {
        // /*!40101 ... ; ... */ 内的 ; 必须参与切分（规格 §8.5 条件注释 fixture）
        List<SplittedStatement> stmts = splitter.split("/*!40101 SET @a=1; SET @b=2 */");
        assertEquals(2, stmts.size());
        assertTrue(stmts.get(0).text().startsWith("/*!40101 SET @a=1"));
        assertTrue(stmts.get(1).text().contains("SET @b=2"));
    }

    @Test
    void delimiterBlockKeepsTriggerBodyAndResets() {
        String sql = String.join("\n",
                "DELIMITER //",
                "CREATE TRIGGER trg BEFORE INSERT ON orders FOR EACH ROW",
                "BEGIN",
                "  INSERT INTO audit VALUES (NEW.id);",
                "  UPDATE counter SET n = n + 1;",
                "END //",
                "DELIMITER ;",
                "CREATE TABLE after_reset (id INT);");
        List<SplittedStatement> stmts = splitter.split(sql);
        assertEquals(2, stmts.size());
        String trigger = stmts.get(0).text();
        assertTrue(trigger.startsWith("CREATE TRIGGER trg"), trigger);
        assertTrue(trigger.contains("INSERT INTO audit VALUES (NEW.id);"));
        assertTrue(trigger.contains("UPDATE counter SET n = n + 1;"));
        assertTrue(trigger.endsWith("END"));
        assertEquals("CREATE TABLE after_reset (id INT)", stmts.get(1).text());
    }

    @Test
    void bomIsStrippedAndCrlfNormalizedWithLineNumbers() {
        String sql = "\uFEFFSELECT 1;\r\nSELECT 2;\r\n";
        List<SplittedStatement> stmts = splitter.split(sql);
        assertEquals(2, stmts.size());
        assertEquals(1, stmts.get(0).startLine());
        assertEquals(1, stmts.get(0).endLine());
        assertEquals(2, stmts.get(1).startLine());
        assertEquals(2, stmts.get(1).endLine());
    }

    @Test
    void schemaQualifiedTableIsOneStatement() {
        List<SplittedStatement> stmts = splitter.split("ALTER TABLE db.orders ADD COLUMN x INT;");
        assertEquals(1, stmts.size());
        assertTrue(stmts.get(0).text().contains("db.orders"));
    }

    @Test
    void multiLineStatementReportsLineRange() {
        List<SplittedStatement> stmts = splitter.split("ALTER TABLE orders\n  ADD COLUMN x INT;");
        assertEquals(1, stmts.size());
        assertEquals(1, stmts.get(0).startLine());
        assertEquals(2, stmts.get(0).endLine());
    }

    @Test
    void lineRangeAccountForBlankLinesBetweenStatements() {
        String sql = "SELECT 1;\n\nALTER TABLE orders\nADD COLUMN x INT;";
        List<SplittedStatement> stmts = splitter.split(sql);
        assertEquals(2, stmts.size());
        assertEquals(3, stmts.get(1).startLine());
        assertEquals(4, stmts.get(1).endLine());
    }

    @Test
    void emptyAndBlankInputYieldNothing() {
        assertEquals(0, splitter.split("").size());
        assertEquals(0, splitter.split("   \n\t ").size());
        assertEquals(0, splitter.split(null).size());
    }
}
