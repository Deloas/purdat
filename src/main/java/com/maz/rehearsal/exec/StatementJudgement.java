package com.maz.rehearsal.exec;

import java.util.List;

/**
 * 单条重建判定（规格 §4 reconstruction / 四套状态之第 4 套）。
 * rebuilt 三态：YES / NO / UNKNOWN；UNKNOWN 必须带原因，禁止落 NO 冒充证据。
 */
public record StatementJudgement(
        String rebuilt,
        String actualAlgorithm,
        String judgementStatus,
        Boolean tableIdEqual,
        List<String> stages,
        List<String> reasons
) {
    public static StatementJudgement unavailable(String reason, List<String> stages) {
        return new StatementJudgement("UNKNOWN", "UNKNOWN", "UNAVAILABLE", null,
                stages == null ? List.of() : stages, List.of(reason));
    }
}
