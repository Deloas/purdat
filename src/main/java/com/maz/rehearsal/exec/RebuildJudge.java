package com.maz.rehearsal.exec;

import com.maz.rehearsal.metrics.H1TableIdAggregator;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * H4 重建/算法判定（实验 §4.2/§4.3/§4.7，产品 §3.6）：
 * 1) 执行失败/跳过 → rebuilt=UNKNOWN + DDL_FAILED/SKIPPED_NO_EVIDENCE；
 * 2) TABLE_ID 证据缺失或分区聚合不全（H1）→ UNKNOWN + TABLE_ID_UNAVAILABLE/PARTITION_EVIDENCE_MISSING；
 * 3) stage 出现 {@code stage/sql/copy to tmp table} → COPY（重建）；
 * 4) stage 出现 {@code stage/innodb/alter table (log apply table)} → INPLACE 重建；
 * 5) TABLE_ID 变化但无上述 stage → 仍判重建 YES，算法 INPLACE_REBUILD，附 STAGE_EVIDENCE_MISSING；
 * 6) TABLE_ID 不变且无重建 stage → rebuilt=NO；探测 INSTANT 成功且无 log apply index → INSTANT，
 *    否则 INPLACE_NON_REBUILD。
 * 注意：INPLACE 非重建也会改 TABLE_ID？实验结论：只有重建才换 TABLE_ID；元数据-only 不变。
 */
@Component
public class RebuildJudge {

    public StatementJudgement judge(String execStatus,
                                    H1TableIdAggregator.Aggregated before,
                                    H1TableIdAggregator.Aggregated after,
                                    List<String> stages,
                                    Boolean instantProbeSupported) {
        List<String> reasons = new ArrayList<>();
        List<String> safeStages = stages == null ? List.of() : stages;

        if ("FAILED".equals(execStatus)) {
            return StatementJudgement.unavailable("DDL_FAILED", safeStages);
        }
        if ("SKIPPED".equals(execStatus)) {
            return StatementJudgement.unavailable("SKIPPED_NO_EVIDENCE", safeStages);
        }

        if (before == null || after == null) {
            return StatementJudgement.unavailable("TABLE_ID_UNAVAILABLE", safeStages);
        }
        if (!before.complete() || !after.complete()) {
            reasons.add("PARTITION_EVIDENCE_MISSING");
            return new StatementJudgement("UNKNOWN", "UNKNOWN", "UNAVAILABLE", null,
                    safeStages, reasons);
        }

        boolean idEqual = H1TableIdAggregator.sameIdSet(before, after);
        boolean copyStage = safeStages.stream().anyMatch(s -> s.contains("stage/sql/copy to tmp table"));
        boolean logApplyTable = safeStages.stream()
                .anyMatch(s -> s.contains("alter table (log apply table)"));
        boolean logApplyIndex = safeStages.stream()
                .anyMatch(s -> s.contains("alter table (log apply index)"));

        // 3) COPY 优先（实验 S05：COPY 全程拷临时表，TABLE_ID 必变）
        if (copyStage) {
            return new StatementJudgement("YES", "COPY", "AVAILABLE", idEqual, safeStages, reasons);
        }
        // 4) INPLACE 重建
        if (logApplyTable || (!idEqual && !safeStages.isEmpty() && hasAlterStage(safeStages))) {
            if (!idEqual && !logApplyTable) {
                reasons.add("STAGE_EVIDENCE_MISSING");
            }
            return new StatementJudgement("YES", "INPLACE_REBUILD", "AVAILABLE", idEqual,
                    safeStages, reasons);
        }
        // 5) TABLE_ID 变了但没有 stage 证据：TABLE_ID 变化本身即重建硬证据（H4），
        //    rebuilt=YES 可判 AVAILABLE；算法无法细分时落 UNKNOWN 并附原因，不冒充。
        if (!idEqual) {
            if (safeStages.isEmpty()) {
                reasons.add("STAGE_EVIDENCE_MISSING");
                return new StatementJudgement("YES", "UNKNOWN", "AVAILABLE", false,
                        safeStages, reasons);
            }
            return new StatementJudgement("YES", "INPLACE_REBUILD", "AVAILABLE", false,
                    safeStages, reasons);
        }

        // 6) TABLE_ID 不变 → 不重建
        if (Boolean.TRUE.equals(instantProbeSupported) && !logApplyIndex) {
            return new StatementJudgement("NO", "INSTANT", "AVAILABLE", true, safeStages, reasons);
        }
        if (logApplyIndex) {
            reasons.add("LOG_APPLY_INDEX_PRESENT");
        }
        return new StatementJudgement("NO", "INPLACE_NON_REBUILD", "AVAILABLE", true,
                safeStages, reasons);
    }

    private static boolean hasAlterStage(List<String> stages) {
        return stages.stream().anyMatch(s -> s.contains("stage/innodb/alter table"));
    }
}
