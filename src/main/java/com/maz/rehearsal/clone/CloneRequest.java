package com.maz.rehearsal.clone;

import com.maz.rehearsal.common.model.DbObject;
import com.maz.rehearsal.common.model.TargetRef;

import java.util.List;

/**
 * 一次克隆请求：runCode 决定容器名；objects 为需要回放结构+搬数的表（VS-1 仅 orders）。
 * requestedMethod 为单次请求覆盖（CLONE/LOGICAL），null 时取 app.clone.method；
 * sourceContainer/donorCloneBase/stageVolume 仅 CLONE 物理路径使用：
 * 共享命名卷 stageVolume 必须已挂到 donor 的 donorCloneBase（见 scripts/setup-source.ps1）。
 * warmDatadirEnabled/warmVolume 仅 LOGICAL 路径使用（VS-6 预热 datadir 模板）。
 */
public record CloneRequest(
        String runCode,
        TargetRef source,
        List<DbObject> objects,
        String schemaName,
        String image,
        String rootPassword,
        int hostPort,
        long bufferPoolBytes,
        String containerNamePrefix,
        int startupTimeoutS,
        int batchSize,
        int fetchSize,
        String requestedMethod,
        boolean logicalFallbackAllowed,
        String sourceContainer,
        String donorCloneBase,
        String stageVolume,
        // VS-6：LOGICAL 路径预热 datadir 模板（开关 + 模板卷名）；CLONE 主路径不读这两个字段
        boolean warmDatadirEnabled,
        String warmVolume
) {
}
