package com.maz.rehearsal.exec;

import com.maz.rehearsal.metrics.H1TableIdAggregator;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * H4 判决分支：COPY stage / log apply table / TABLE_ID 变化 / INSTANT / 失败跳过 / 证据缺失。
 */
class RebuildJudgeTest {

    private final RebuildJudge judge = new RebuildJudge();

    private static H1TableIdAggregator.Aggregated singleId(String id) {
        return H1TableIdAggregator.aggregate(
                List.of(new H1TableIdAggregator.IdRow("db/t", id)), 0);
    }

    @Test
    void unchangedIdWithInstantProbeIsNoRebuildInstant() {
        StatementJudgement j = judge.judge("APPLIED", singleId("1068"), singleId("1068"),
                List.of("stage/sql/altering table",
                        "stage/sql/committing alter table to storage engine"),
                Boolean.TRUE);

        assertEquals("NO", j.rebuilt());
        assertEquals("INSTANT", j.actualAlgorithm());
        assertEquals("AVAILABLE", j.judgementStatus());
        assertTrue(j.tableIdEqual());
        assertTrue(j.reasons().isEmpty());
    }

    @Test
    void copyStageMeansYesCopyEvenIfIdChanged() {
        StatementJudgement j = judge.judge("APPLIED", singleId("1641"), singleId("1646"),
                List.of("stage/sql/copy to tmp table"), Boolean.FALSE);

        assertEquals("YES", j.rebuilt());
        assertEquals("COPY", j.actualAlgorithm());
        assertEquals("AVAILABLE", j.judgementStatus());
        assertFalse(j.tableIdEqual());
    }

    @Test
    void logApplyTableMeansInplaceRebuild() {
        StatementJudgement j = judge.judge("APPLIED", singleId("1663"), singleId("1669"),
                List.of("stage/innodb/alter table (log apply table)"), Boolean.FALSE);

        assertEquals("YES", j.rebuilt());
        assertEquals("INPLACE_REBUILD", j.actualAlgorithm());
        assertEquals("AVAILABLE", j.judgementStatus());
    }

    @Test
    void changedIdWithoutStageEvidenceIsYesUnknownAvailableWithReason() {
        StatementJudgement j = judge.judge("APPLIED", singleId("1067"), singleId("1073"),
                List.of(), Boolean.TRUE);

        assertEquals("YES", j.rebuilt());
        assertEquals("UNKNOWN", j.actualAlgorithm());
        assertEquals("AVAILABLE", j.judgementStatus());
        assertTrue(j.reasons().contains("STAGE_EVIDENCE_MISSING"));
    }

    /**
     * 事故夹具（e2e-evidence/vs7-workload/demo/RH-20261218-0015.json，sysbench 8 线程负载）：
     * TABLE_ID 1071→1078 证明 FORCE 发生重建，但 history_long 被负载冲掉导致 stageEvents=[]。
     * 必须诚实输出 YES/UNKNOWN + STAGE_EVIDENCE_MISSING，严禁回退成猜测的 COPY/INPLACE 算法名。
     */
    @Test
    void rh202612180015FloodedEmptyStageFixtureKeepsReasonCodeAndNoFakeAlgorithm() {
        StatementJudgement j = judge.judge("APPLIED", singleId("1071"), singleId("1078"),
                List.of(), Boolean.FALSE);

        assertEquals("YES", j.rebuilt());
        assertEquals("UNKNOWN", j.actualAlgorithm());
        assertEquals("AVAILABLE", j.judgementStatus());
        assertFalse(j.tableIdEqual());
        assertEquals(List.of("STAGE_EVIDENCE_MISSING"), j.reasons());
    }

    /**
     * 修复后同一场景：DDL 期间旁路轮询在负载下捕获到真实 INPLACE 重建序列
     * （2026-12-18 容器实测 100ms 轮询 events_stages_current+history 所得，EVENT_ID 64-94）。
     * 此时必须判 INPLACE_REBUILD/AVAILABLE 且不再挂 STAGE_EVIDENCE_MISSING；
     * 序列中没有 copy to tmp table，不得误判 COPY。
     */
    @Test
    void floodedRunRecoveredByLiveStageSequenceIsInplaceRebuild() {
        List<String> liveStages = List.of(
                "stage/innodb/alter table (read PK and internal sort)",
                "stage/sql/altering table",
                "stage/innodb/alter table (insert)",
                "stage/innodb/alter table (merge sort)",
                "stage/innodb/alter table (log apply table)",
                "stage/innodb/alter table (end)",
                "stage/sql/committing alter table to storage engine");

        StatementJudgement j = judge.judge("APPLIED", singleId("1071"), singleId("1078"),
                liveStages, Boolean.FALSE);

        assertEquals("YES", j.rebuilt());
        assertEquals("INPLACE_REBUILD", j.actualAlgorithm());
        assertEquals("AVAILABLE", j.judgementStatus());
        assertFalse(j.tableIdEqual());
        assertTrue(j.reasons().isEmpty(), "完整 stage 证据下不应再有缺失原因码: " + j.reasons());
    }

    @Test
    void failedStatementIsUnknownUnavailableDdlFailed() {
        StatementJudgement j = judge.judge("FAILED", null, null, List.of(), null);
        assertEquals("UNKNOWN", j.rebuilt());
        assertEquals("UNKNOWN", j.actualAlgorithm());
        assertEquals("UNAVAILABLE", j.judgementStatus());
        assertTrue(j.reasons().contains("DDL_FAILED"));
    }

    @Test
    void skippedStatementCarriesSkipReason() {
        StatementJudgement j = judge.judge("SKIPPED", null, null, List.of(), null);
        assertEquals("UNKNOWN", j.rebuilt());
        assertEquals("UNAVAILABLE", j.judgementStatus());
        assertTrue(j.reasons().contains("SKIPPED_NO_EVIDENCE"));
    }

    @Test
    void missingTableIdEvidenceIsUnavailable() {
        StatementJudgement j = judge.judge("APPLIED", null, singleId("1068"), List.of(), Boolean.TRUE);
        assertEquals("UNKNOWN", j.rebuilt());
        assertEquals("UNAVAILABLE", j.judgementStatus());
        assertTrue(j.reasons().contains("TABLE_ID_UNAVAILABLE"));
    }

    @Test
    void incompletePartitionEvidenceIsUnavailable() {
        H1TableIdAggregator.Aggregated incomplete = H1TableIdAggregator.aggregate(List.of(
                new H1TableIdAggregator.IdRow("db/t#p#p0", "1340"),
                new H1TableIdAggregator.IdRow("db/t#p#p1", "1341")), 3);

        StatementJudgement j = judge.judge("APPLIED", incomplete, incomplete, List.of(), Boolean.TRUE);
        assertEquals("UNKNOWN", j.rebuilt());
        assertEquals("UNAVAILABLE", j.judgementStatus());
        assertTrue(j.reasons().contains("PARTITION_EVIDENCE_MISSING"));
        assertNull(j.tableIdEqual());
    }

    @Test
    void logApplyIndexWithoutIdChangeIsNonRebuildWithReason() {
        StatementJudgement j = judge.judge("APPLIED", singleId("1625"), singleId("1625"),
                List.of("stage/innodb/alter table (log apply index)"), Boolean.FALSE);
        assertEquals("NO", j.rebuilt());
        assertEquals("INPLACE_NON_REBUILD", j.actualAlgorithm());
        assertTrue(j.reasons().contains("LOG_APPLY_INDEX_PRESENT"));
    }
}
