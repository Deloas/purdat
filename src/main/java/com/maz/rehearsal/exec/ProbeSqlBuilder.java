package com.maz.rehearsal.exec;

import com.maz.rehearsal.common.model.DbObject;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * H3 探测阶梯 SQL 构造（实验 §4.7 / 产品 §3.6 H3）。
 * 关键语义（实验 §4.7 实测）：
 * - INSTANT 探测禁止带 LOCK 子句，否则 1221 是我们 SQL 构造错误，不是 INSTANT 不支持；
 * - INPLACE 探测默认 LOCK=NONE；FULLTEXT 类按 H2 解析降级 LOCK=SHARED；
 * - COPY 探测不带 LOCK（COPY 天然阻塞写，加 LOCK 反而改变语义）。
 * 探测必须把目标表替换成影子表 {@code _probe_<seq>_<level>}，避免污染正式批次。
 */
public final class ProbeSqlBuilder {

    private ProbeSqlBuilder() {}

    private static final Pattern ALTER_HEAD = Pattern.compile(
            "^(\\s*ALTER\\s+TABLE\\s+(?:IF\\s+EXISTS\\s+)?(?:`?[\\w$]+`?\\s*\\.\\s*)?`?)[\\w$]+(`?[\\s\\S]*)$",
            Pattern.CASE_INSENSITIVE);

    public enum Level {
        INSTANT("INSTANT", null),
        INPLACE_NONE("INPLACE", "NONE"),
        INPLACE_SHARED("INPLACE", "SHARED"),
        COPY("COPY", null);

        public final String algorithm;
        public final String lock;

        Level(String algorithm, String lock) {
            this.algorithm = algorithm;
            this.lock = lock;
        }
    }

    /** 把 ALTER 目标表改写为影子表并追加算法/锁子句。 */
    public static String build(String rawAlterSql, DbObject original, String shadowTableName, Level level) {
        String sql = rawAlterSql.trim();
        if (sql.endsWith(";")) {
            sql = sql.substring(0, sql.length() - 1).trim();
        }
        Matcher m = ALTER_HEAD.matcher(sql);
        String rewritten;
        if (m.matches()) {
            // shadowTableName 由编排器按 seq/level 生成（[a-z0-9_]），可直接拼接
            rewritten = m.group(1) + shadowTableName + m.group(2);
        } else {
            // 兜底：直接在 ALTER TABLE 后的第一个标识符替换（理论上分类器已保证是 ALTER）
            rewritten = sql.replaceFirst("(?i)(ALTER\\s+TABLE\\s+(?:`?[\\w$]+`?\\s*\\.\\s*)?`?)[\\w$]+`?",
                    "$1" + shadowTableName);
        }
        StringBuilder sb = new StringBuilder(rewritten);
        sb.append(", ALGORITHM=").append(level.algorithm);
        if (level.lock != null) {
            sb.append(", LOCK=").append(level.lock);
        }
        return sb.toString();
    }

    /** 仅构造算法子句（单测 H3：验证 INSTANT 无 LOCK、INPLACE 带 NONE）。 */
    public static String clause(Level level) {
        StringBuilder sb = new StringBuilder("ALGORITHM=").append(level.algorithm);
        if (level.lock != null) {
            sb.append(", LOCK=").append(level.lock);
        }
        return sb.toString();
    }
}
