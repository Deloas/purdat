package com.maz.rehearsal.store;

import java.time.LocalDateTime;

/** rehearsal_run 读取行（GET /api/runs/{code} 用）。 */
public record RunRow(
        long id,
        String runCode,
        long changeOrderId,
        String mode,
        String status,
        String cloneMethod,
        String serverVersion,
        String envFingerprint,
        long seed,
        String sqlMode,
        int hardTimeoutS,
        Long cloneRows,
        Long cloneDataBytes,
        Long cloneIndexBytes,
        Long bufferPoolBytes,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        Long durationMs,
        String errorCode,
        String errorMessage,
        String fingerprintSha256,
        String reportJson,
        String markdown,
        LocalDateTime createdAt
) {
}
