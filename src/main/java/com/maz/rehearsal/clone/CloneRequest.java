package com.maz.rehearsal.clone;

import com.maz.rehearsal.common.model.DbObject;
import com.maz.rehearsal.common.model.TargetRef;

import java.util.List;

/**
 * 一次克隆请求：runCode 决定容器名；objects 为需要回放结构+搬数的表（VS-1 仅 orders）。
 * requestedMethod 为单次请求覆盖（CLONE/LOGICAL），null 时取 app.clone.method；
 * sourceContainer/donorCloneBase/stagingDir 仅 CLONE 物理路径使用。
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
        String stagingDir
) {
}
