package com.maz.rehearsal.clone;

import java.util.List;

/** 一次性克隆实例句柄（规格 §1 CloneProvisioner.provision 产物）。 */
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
        long verifyMs
) {
}
