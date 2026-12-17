package com.maz.rehearsal.exec;

/**
 * H2 解析出的错误证据（实验 §4.6：不依赖错误码枚举，逐字 message 正则解析）。
 * 例：errno=1846 文案 "ALGORITHM=COPY is not supported. Reason: ... Try ALGORITHM=INPLACE."
 * 例：errno=1845 文案 "ALGORITHM=INPLACE is not supported. Reason: ... Try LOCK=SHARED."
 */
public record MySqlErrorEvidence(
        Integer errno,
        String sqlState,
        String rawMessage,
        String reason,
        String tryHint,
        String algorithmClause,
        String lockClause,
        boolean lockProblem,
        boolean algorithmProblem
) {
}
