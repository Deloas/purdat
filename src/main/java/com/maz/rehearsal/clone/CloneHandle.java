package com.maz.rehearsal.clone;

import java.util.List;

/**
 * 一次性克隆实例句柄（规格 §1 CloneProvisioner.provision 产物）。
 * requestedMethod/actualMethod 区分「配置请求的路径」与「降级后实际落地的路径」：
 * CLONE 主路径失败且允许兜底时，actualMethod=LOGICAL、fallbackReason 记录降级原因。
 * physicalCloneMs、datadirPrepareMs 等物理段仅 CLONE 路径有值；LOGICAL 路径为 null（禁止补 0 冒充测量）。
 *
 * <p>VS-2.1 物理路径复用 fixture 级共享命名卷 stageVolume（不随 run 删除）；
 * donorDir 是 donor 挂载点内的本次副本子目录，destroy 只删该子目录与测量容器。
 *
 * <p>VS-6：LOGICAL 预热句柄复用 stageVolume 字段承载本次一次性数据卷 rh-run-data-&lt;suffix&gt;
 * （destroy 时删除）；CLONE 句柄该字段仍是 fixture 级共享卷，由 PhysicalCloneProvisioner 处理。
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
        String stageVolume
) {

    /** 降级场景：保留逻辑克隆句柄的全部测量值，仅补上方法语义与降级原因。 */
    public static CloneHandle withFallback(CloneHandle h, String requestedMethod, String reason) {
        return new CloneHandle(h.runCode(), h.containerName(), h.host(), h.port(), h.user(),
                h.password(), h.schema(), h.jdbcUrl(), h.startedAtEpochMs(), h.warnings(),
                h.stats(), h.startContainerMs(), h.logicalCloneMs(), h.verifyMs(),
                requestedMethod, "LOGICAL", reason,
                // 保留预热 LOGICAL 句柄的一次性数据卷名，使 Routing 分发到 logical.destroy 时能清理
                null, null, null, null, null, h.stageVolume());
    }
}
