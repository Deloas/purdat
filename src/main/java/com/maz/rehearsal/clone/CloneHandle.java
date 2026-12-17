package com.maz.rehearsal.clone;

import java.util.List;

/**
 * 一次性克隆实例句柄（规格 §1 CloneProvisioner.provision 产物）。
 * requestedMethod/actualMethod 区分「配置请求的路径」与「降级后实际落地的路径」：
 * CLONE 主路径失败且允许兜底时，actualMethod=LOGICAL、fallbackReason 记录降级原因。
 * physicalCloneMs、datadirPrepareMs 等物理段仅 CLONE 路径有值；LOGICAL 路径为 null（禁止补 0 冒充测量）。
 */
public record CloneHandle(
        String runCode,
        String containerName,
        String host,
        int port,
        String user,
        String password,
        String schema,
        String jdbcUrl,
        long startedAtEpochMs,
        List<String> warnings,
        CloneStats stats,
        long startContainerMs,
        long logicalCloneMs,
        long verifyMs,
        String requestedMethod,
        String actualMethod,
        String fallbackReason,
        Long physicalCloneMs,
        Long physicalCloneBytes,
        Long datadirPrepareMs,
        String donorContainer,
        String donorDir,
        String dataVolume,
        String hostStageDir
) {

    /** 降级场景：保留逻辑克隆句柄的全部测量值，仅补上方法语义与降级原因。 */
    public static CloneHandle withFallback(CloneHandle h, String requestedMethod, String reason) {
        return new CloneHandle(h.runCode(), h.containerName(), h.host(), h.port(), h.user(),
                h.password(), h.schema(), h.jdbcUrl(), h.startedAtEpochMs(), h.warnings(),
                h.stats(), h.startContainerMs(), h.logicalCloneMs(), h.verifyMs(),
                requestedMethod, "LOGICAL", reason,
                null, null, null, null, null, null, null);
    }
}
