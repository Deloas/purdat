package com.maz.rehearsal.clone;

import com.maz.rehearsal.common.model.DbObject;
import com.maz.rehearsal.common.model.TargetRef;

import java.util.List;

/** 一次克隆请求：runCode 决定容器名；objects 为需要回放结构+搬数的表（VS-1 仅 orders）。 */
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
        int fetchSize
) {
}
