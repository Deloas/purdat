package com.maz.rehearsal.metrics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * stage 白名单必须保留 H4 判定依赖的全部关键 stage，同时过滤通用生命周期噪声。
 */
class EvidenceStageWhitelistTest {

    @Test
    void keepsH4CriticalStages() {
        assertTrue(EvidenceCollector.isDdlEvidenceStage("stage/sql/copy to tmp table"));
        assertTrue(EvidenceCollector.isDdlEvidenceStage("stage/innodb/alter table (log apply table)"));
        assertTrue(EvidenceCollector.isDdlEvidenceStage("stage/innodb/alter table (log apply index)"));
        assertTrue(EvidenceCollector.isDdlEvidenceStage("stage/innodb/alter table (read PK and internal sort)"));
        assertTrue(EvidenceCollector.isDdlEvidenceStage("stage/sql/altering table"));
        assertTrue(EvidenceCollector.isDdlEvidenceStage(
                "stage/sql/committing alter table to storage engine"));
    }

    @Test
    void filtersGenericLifecycleNoise() {
        assertFalse(EvidenceCollector.isDdlEvidenceStage("stage/sql/starting"));
        assertFalse(EvidenceCollector.isDdlEvidenceStage("stage/sql/checking permissions"));
        assertFalse(EvidenceCollector.isDdlEvidenceStage("stage/sql/Opening tables"));
        assertFalse(EvidenceCollector.isDdlEvidenceStage("stage/sql/init"));
        assertFalse(EvidenceCollector.isDdlEvidenceStage("stage/sql/optimizing"));
        assertFalse(EvidenceCollector.isDdlEvidenceStage("stage/sql/statistics"));
        assertFalse(EvidenceCollector.isDdlEvidenceStage("stage/sql/preparing"));
        assertFalse(EvidenceCollector.isDdlEvidenceStage("stage/sql/executing"));
        assertFalse(EvidenceCollector.isDdlEvidenceStage("stage/sql/cleaning up"));
        assertFalse(EvidenceCollector.isDdlEvidenceStage(null));
    }
}
