package com.maz.rehearsal.exec;

import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * H2：MySQL 错误文案解析（实验 §4.6 / 产品 §3.6 H2）。
 * 判定锁/算法问题不能只看 errno 数字（1845/1846 文案随版本变化），
 * 必须从逐字保留的 error_message_raw 中解析 Reason/Try/LOCK/ALGORITHM。
 */
@Component
public class MySqlErrorMessageParser {

    private static final Pattern REASON = Pattern.compile(
            "Reason\\s*:\\s*(.+?)(?:\\s*Try\\s+[A-Z_]+\\s*=|$)", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TRY = Pattern.compile(
            "Try\\s+(.+?)\\s*$", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ALGO_CLAUSE = Pattern.compile(
            "ALGORITHM\\s*=\\s*([A-Z_]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOCK_CLAUSE = Pattern.compile(
            "LOCK\\s*=\\s*([A-Z_]+)", Pattern.CASE_INSENSITIVE);

    public MySqlErrorEvidence parse(Integer errno, String sqlState, String rawMessage) {
        String msg = rawMessage == null ? "" : rawMessage;
        String reason = group(REASON, msg);
        String tryHint = group(TRY, msg);
        String algo = group(ALGO_CLAUSE, msg);
        String lock = group(LOCK_CLAUSE, msg);

        boolean lockProblem = containsLockProblem(msg, reason);
        boolean algorithmProblem = containsAlgorithmProblem(msg, reason, algo);

        return new MySqlErrorEvidence(errno, sqlState, msg, reason, tryHint,
                algo == null ? null : algo.toUpperCase(),
                lock == null ? null : lock.toUpperCase(),
                lockProblem, algorithmProblem);
    }

    /** 锁子句不兼容：文案明确出现 LOCK 与 not supported / cannot / incompatible / concurrent 等。 */
    static boolean containsLockProblem(String msg, String reason) {
        String whole = (msg + " " + (reason == null ? "" : reason)).toLowerCase();
        boolean mentionsLock = whole.contains("lock=") || whole.contains("lock clause")
                || whole.contains("locking") || whole.contains("concurrent dml");
        boolean incompatible = whole.contains("not supported") || whole.contains("cannot")
                || whole.contains("incompatible") || whole.contains("disallowed")
                || whole.contains("only supports") || whole.contains("but");
        // 1845 经典形态：ALGORITHM=INPLACE ... Try LOCK=SHARED
        boolean tryLockShared = whole.contains("try lock=shared") || whole.contains("try lock=exclusive");
        return mentionsLock && (incompatible || tryLockShared);
    }

    /** 算法不支持：ALGORITHM=xxx 子句被拒（1846 经典形态），或 Reason 明确 algorithm。 */
    static boolean containsAlgorithmProblem(String msg, String reason, String algoClause) {
        String whole = (msg + " " + (reason == null ? "" : reason)).toLowerCase();
        if (algoClause != null && (whole.contains("is not supported") || whole.contains("not supported"))) {
            return true;
        }
        return whole.contains("algorithm") && (whole.contains("not supported")
                || whole.contains("cannot be used") || whole.contains("unsupported"));
    }

    private static String group(Pattern p, String msg) {
        Matcher m = p.matcher(msg);
        if (m.find()) {
            String g = m.group(1);
            return g == null ? null : g.trim();
        }
        return null;
    }
}
