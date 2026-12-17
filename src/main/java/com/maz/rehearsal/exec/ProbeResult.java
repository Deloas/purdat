package com.maz.rehearsal.exec;

/** 单个探测阶梯级别的真实执行证据（在影子表上跑，不碰正式批次对象）。 */
public record ProbeResult(
        String level,
        String algorithm,
        String lock,
        String probeSql,
        String status,           // APPLIED | FAILED
        Integer errno,
        String sqlState,
        String messageRaw,
        MySqlErrorEvidence errorEvidence,
        long elapsedClientMs,
        boolean constructionError
) {
    public boolean supported() {
        return "APPLIED".equals(status);
    }
}
