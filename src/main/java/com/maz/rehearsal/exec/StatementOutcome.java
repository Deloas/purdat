package com.maz.rehearsal.exec;

/** 单条 JDBC 执行的原始结果（返回码与 message 逐字留证，规格 §5 S4）。 */
public record StatementOutcome(
        String status,          // APPLIED | FAILED
        Integer errno,
        String sqlState,
        String messageRaw,
        long elapsedClientMs,
        long updateCount
) {
    public static StatementOutcome applied(long elapsedMs, long updateCount) {
        return new StatementOutcome("APPLIED", null, null, null, elapsedMs, updateCount);
    }

    public static StatementOutcome failed(long elapsedMs, int errno, String sqlState, String message) {
        return new StatementOutcome("FAILED", errno, sqlState, message, elapsedMs, 0);
    }

    public boolean applied() {
        return "APPLIED".equals(status);
    }
}
