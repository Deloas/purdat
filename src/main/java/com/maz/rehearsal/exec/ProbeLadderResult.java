package com.maz.rehearsal.exec;

import java.util.List;

/** 一条 ALTER 的完整探测阶梯；nonAlter=true 表示该语句类型不适用探测。 */
public record ProbeLadderResult(
        boolean applicable,
        Boolean instantSupported,
        List<ProbeResult> attempts
) {
    public static ProbeLadderResult notApplicable() {
        return new ProbeLadderResult(false, null, List.of());
    }
}
