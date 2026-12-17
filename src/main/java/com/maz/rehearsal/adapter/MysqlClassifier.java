package com.maz.rehearsal.adapter;

import com.maz.rehearsal.common.model.DbObject;
import com.maz.rehearsal.common.model.DdlType;
import com.maz.rehearsal.common.model.ParseIssue;
import com.maz.rehearsal.common.model.ParseStatus;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.alter.Alter;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 保守正则分类（规格 §8.3）+ JSqlParser 可选校正（规格 §8.1：只能当校准器，不是唯一来源）。
 * 匹配不上落 UNKNOWN，原文照跑，让 MySQL 当裁判。
 */
@Component
public class MysqlClassifier {

    private static final Pattern ALTER_TABLE = Pattern.compile(
            "^\\s*ALTER\\s+TABLE\\s+(?:IF\\s+EXISTS\\s+)?"
                    + "(?:(`?)(?<schema>[\\w$]+)\\1\\s*\\.\\s*)?"
                    + "`?(?<table>[\\w$]+)`?",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern CREATE_TABLE = Pattern.compile(
            "^\\s*CREATE\\s+(?:TEMPORARY\\s+)?TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?"
                    + "(?:(`?)(?<schema>[\\w$]+)\\1\\s*\\.\\s*)?`?(?<table>[\\w$]+)`?",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern CREATE_INDEX = Pattern.compile(
            "^\\s*CREATE\\s+(?:UNIQUE\\s+|FULLTEXT\\s+|SPATIAL\\s+)?INDEX\\s+`?[\\w$]+`?\\s+"
                    + "ON\\s+(?:(`?)(?<schema>[\\w$]+)\\1\\s*\\.\\s*)?`?(?<table>[\\w$]+)`?",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern CREATE_ROUTINE = Pattern.compile(
            "^\\s*CREATE\\s+(?:DEFINER\\s*=\\s*\\S+\\s+)?(?:DEFINER\\s*=\\s*`?[\\w%.-]+`?@`?[\\w%.-]+`?\\s+)?"
                    + "(PROCEDURE|FUNCTION|TRIGGER|EVENT)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern DROP_OBJECT = Pattern.compile(
            "^\\s*DROP\\s+(?:TEMPORARY\\s+)?(?:TABLE|INDEX|VIEW|PROCEDURE|FUNCTION|TRIGGER|EVENT)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TRUNCATE = Pattern.compile(
            "^\\s*TRUNCATE\\s+(?:TABLE\\s+)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern RENAME = Pattern.compile(
            "^\\s*RENAME\\s+TABLE\\s+", Pattern.CASE_INSENSITIVE);

    public Classification classify(String sql) {
        List<ParseIssue> issues = new ArrayList<>();
        String head = stripLeadingComments(sql);

        // ---- 非 DDL 白名单：不进执行列表（规格 §8.3） ----
        if (head.matches("(?is)^\\s*SET\\b.*")) {
            boolean tx = head.toLowerCase().contains("autocommit");
            if (head.toLowerCase().contains("sql_mode")) {
                // 脚本里的 SET sql_mode 一律忽略：sql_mode 只认 ChangeSet 受控值（规格 §8.3 / 实验 §5.4）
                issues.add(new ParseIssue("SQL_MODE_IGNORED",
                        "脚本中的 SET sql_mode 已忽略；执行会话只使用 ChangeSet.sqlMode 受控值", null));
            }
            return new Classification(DdlType.NON_DDL, null, ParseStatus.OK, issues,
                    false, false, tx, "REGEX");
        }
        if (head.matches("(?is)^\\s*USE\\s+.*")
                || head.matches("(?is)^\\s*(INSERT|UPDATE|DELETE|SELECT|REPLACE|SHOW|EXPLAIN|DESC|DESCRIBE)\\b.*")) {
            return new Classification(DdlType.NON_DDL, null, ParseStatus.OK, issues,
                    false, false, false, "REGEX");
        }
        if (head.matches("(?is)^\\s*(BEGIN|START\\s+TRANSACTION|COMMIT|ROLLBACK)\\b.*")) {
            return new Classification(DdlType.NON_DDL, null, ParseStatus.OK, issues,
                    false, false, true, "REGEX");
        }

        // ---- DDL 白名单 ----
        Matcher m = ALTER_TABLE.matcher(head);
        if (m.find()) {
            DbObject obj = new DbObject(m.group("schema"), m.group("table"));
            String rest = head.substring(m.end());
            String kind = classifyAlterSubOperation(rest);
            Classification base = new Classification(kind, obj, ParseStatus.OK, issues,
                    true, false, false, "REGEX");
            return enhanceWithJsqlParser(sql, base, issues);
        }

        m = CREATE_TABLE.matcher(head);
        if (m.find()) {
            DbObject obj = new DbObject(m.group("schema"), m.group("table"));
            return enhanceWithJsqlParser(sql, new Classification(DdlType.CREATE_TABLE, obj,
                    ParseStatus.OK, issues, true, false, false, "REGEX"), issues);
        }
        m = CREATE_INDEX.matcher(head);
        if (m.find()) {
            DbObject obj = new DbObject(m.group("schema"), m.group("table"));
            return new Classification(DdlType.CREATE_INDEX, obj, ParseStatus.OK, issues,
                    true, false, false, "REGEX");
        }
        if (CREATE_ROUTINE.matcher(head).find()) {
            // VS-1 执行器对存储程序体直接 SKIPPED+UNSUPPORTED，不进探测阶梯（规格 §8.3）
            return new Classification(DdlType.CREATE_ROUTINE, null, ParseStatus.OK, issues,
                    true, true, false, "REGEX");
        }
        if (DROP_OBJECT.matcher(head).find()) {
            return new Classification(DdlType.DROP_OBJECT, extractObjectNameLoose(head),
                    ParseStatus.OK, issues, true, false, false, "REGEX");
        }
        if (TRUNCATE.matcher(head).find()) {
            return new Classification(DdlType.TRUNCATE_TABLE, extractObjectNameLoose(head),
                    ParseStatus.OK, issues, true, false, false, "REGEX");
        }
        if (RENAME.matcher(head).find()) {
            return new Classification(DdlType.RENAME_OBJECT, extractObjectNameLoose(head),
                    ParseStatus.OK, issues, true, false, false, "REGEX");
        }
        if (head.matches("(?is)^\\s*(ALTER|CREATE|DROP|TRUNCATE|RENAME)\\b.*")) {
            // 白名单前缀但正则未覆盖：不丢原文，标 UNKNOWN 交给 MySQL 裁判
            issues.add(new ParseIssue("CLASSIFIER_UNKNOWN",
                    "保守正则未识别的 DDL 子类，保留原文执行", null));
            return new Classification(DdlType.UNKNOWN, extractObjectNameLoose(head),
                    ParseStatus.OK, issues, true, false, false, "REGEX");
        }

        issues.add(new ParseIssue("NON_DDL_UNRECOGNIZED", "无法识别的语句前缀，按非变更语句忽略", null));
        return new Classification(DdlType.NON_DDL, null, ParseStatus.FALLBACK, issues,
                false, false, false, "REGEX");
    }

    /** 规格 §8.3 的操作子类关键字匹配顺序。 */
    static String classifyAlterSubOperation(String rest) {
        String r = rest == null ? "" : rest;
        if (Pattern.compile("(?is)^\\s*ADD\\s+(?:UNIQUE\\s+|FULLTEXT\\s+|SPATIAL\\s+)?(?:INDEX|KEY)\\b").matcher(r).find()
                || Pattern.compile("(?is)^\\s*ADD\\s+INDEX\\b").matcher(r).find()) {
            return DdlType.ALTER_ADD_INDEX;
        }
        if (Pattern.compile("(?is)^\\s*ADD\\s+(?:COLUMN\\s+)?").matcher(r).find()) {
            return DdlType.ALTER_ADD_COLUMN;
        }
        if (Pattern.compile("(?is)^\\s*DROP\\s+COLUMN\\b").matcher(r).find()) {
            return DdlType.ALTER_DROP_COLUMN;
        }
        if (Pattern.compile("(?is)^\\s*DROP\\s+(?:INDEX|KEY)\\b").matcher(r).find()) {
            return DdlType.ALTER_DROP_INDEX;
        }
        if (Pattern.compile("(?is)^\\s*MODIFY\\s+(?:COLUMN\\s+)?").matcher(r).find()) {
            return DdlType.ALTER_MODIFY_COLUMN;
        }
        if (Pattern.compile("(?is)^\\s*CHANGE\\s+(?:COLUMN\\s+)?").matcher(r).find()) {
            return DdlType.ALTER_CHANGE_COLUMN;
        }
        if (Pattern.compile("(?is)^\\s*RENAME\\s+COLUMN\\b").matcher(r).find()) {
            return DdlType.ALTER_RENAME_COLUMN;
        }
        if (Pattern.compile("(?is)^\\s*RENAME\\s+(?:TO|AS)\\b").matcher(r).find()) {
            return DdlType.ALTER_OTHER;
        }
        if (Pattern.compile("(?is)^\\s*ALTER\\s+COLUMN\\b[\\s\\S]*\\b(?:SET|DROP)\\s+DEFAULT\\b").matcher(r).find()) {
            return DdlType.ALTER_COLUMN_DEFAULT;
        }
        if (Pattern.compile("(?is)\\bENGINE\\s*=").matcher(r).find()) {
            return DdlType.ALTER_ENGINE;
        }
        return DdlType.ALTER_OTHER;
    }

    /** JSqlParser 校正：成功则用其表名校正；抛异常不阻断，标 FALLBACK 回退正则（规格 §8.1）。 */
    private Classification enhanceWithJsqlParser(String sql, Classification regex, List<ParseIssue> issues) {
        try {
            Statement stmt = CCJSqlParserUtil.parse(sql);
            DbObject corrected = regex.object();
            if (stmt instanceof Alter alter && alter.getTable() != null) {
                String name = alter.getTable().getName();
                String schema = alter.getTable().getSchemaName();
                if (name != null) {
                    corrected = new DbObject(schema, name.replace("`", ""));
                }
            }
            return new Classification(regex.kind(), corrected, ParseStatus.OK, issues,
                    regex.executable(), regex.routineBody(), regex.transactionControl(),
                    "REGEX+JSQLPARSER");
        } catch (Exception e) {
            List<ParseIssue> all = new ArrayList<>(issues);
            all.add(new ParseIssue("JSQLPARSER_FALLBACK",
                    "JSqlParser 解析失败，回退保守正则：" + safeMessage(e), null));
            return new Classification(regex.kind(), regex.object(), ParseStatus.FALLBACK, all,
                    regex.executable(), regex.routineBody(), regex.transactionControl(), "REGEX");
        }
    }

    private static String safeMessage(Exception e) {
        String m = e.getMessage();
        if (m == null) {
            return e.getClass().getSimpleName();
        }
        return m.length() > 300 ? m.substring(0, 300) : m;
    }

    /** 去掉语句前导空白与注释，便于前缀匹配（不处理字符串内内容，仅扫描开头）。 */
    static String stripLeadingComments(String sql) {
        if (sql == null) {
            return "";
        }
        int i = 0;
        int n = sql.length();
        while (i < n) {
            char c = sql.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '#' || (c == '-' && i + 1 < n && sql.charAt(i + 1) == '-'
                    && (i + 2 >= n || Character.isWhitespace(sql.charAt(i + 2))))) {
                while (i < n && sql.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && sql.charAt(i + 1) == '*') {
                int end = sql.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
            } else {
                break;
            }
        }
        return sql.substring(i);
    }

    private static DbObject extractObjectNameLoose(String head) {
        Matcher m = Pattern.compile(
                "(?:TABLE|INDEX|VIEW)?\\s*(?:IF\\s+(?:NOT\\s+)?EXISTS\\s+)?"
                        + "(?:(`?)(?<schema>[\\w$]+)\\1\\s*\\.\\s*)?`?(?<name>[\\w$]+)`?",
                Pattern.CASE_INSENSITIVE).matcher(head);
        return m.find() ? new DbObject(m.group("schema"), m.group("name")) : null;
    }
}
