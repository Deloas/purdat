package com.maz.rehearsal.lock;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 长事务预检纯判定单测（VS-2）：CLEAN / WARN / BLOCKED / SCENARIO / UNAVAILABLE 五态，
 * 以及 age &gt;= 阈值的边界（SQL 用 TIMESTAMPDIFF 取整秒，边界必须按 >= 处理）。
 */
class LongTransactionPrecheckTest {

    private LongTransactionPrecheck.Row trx(String id, String threadId, long ageS) {
        return new LongTransactionPrecheck.Row(id, threadId, ageS, "RUNNING",
                "UPDATE orders SET status=1 WHERE id=9", 1L, 1L);
    }

    @Test
    void emptyOrYoungTransactionsAreClean() {
        LongTransactionPrecheck.Snapshot empty =
                LongTransactionPrecheck.evaluate(List.of(), 3, false, true, null);
        assertEquals(LongTransactionPrecheck.CLEAN, empty.status());
        assertFalse(empty.hit());
        assertFalse(empty.ddlBlocked());

        // age=2 < threshold=3，即使 block=true 也不命中
        LongTransactionPrecheck.Snapshot young =
                LongTransactionPrecheck.evaluate(List.of(trx("t1", "11", 2)), 3, false, true, null);
        assertEquals(LongTransactionPrecheck.CLEAN, young.status());
        assertFalse(young.hit());
    }

    @Test
    void ageEqualToThresholdHits() {
        LongTransactionPrecheck.Snapshot boundary =
                LongTransactionPrecheck.evaluate(List.of(trx("t1", "11", 3)), 3, false, false, null);
        assertTrue(boundary.hit());
        assertEquals(LongTransactionPrecheck.WARN, boundary.status());
    }

    @Test
    void hitWithBlockEnabledBlocksDdl() {
        LongTransactionPrecheck.Snapshot s = LongTransactionPrecheck.evaluate(
                List.of(trx("t1", "11", 40), trx("t2", "12", 9)), 3, false, true, null);
        assertEquals(LongTransactionPrecheck.BLOCKED, s.status());
        assertTrue(s.hit());
        assertTrue(s.ddlBlocked(), "非演练命中且 long-trx-block-ddl=true 必须阻断");
        assertEquals(2, s.transactions().size());
        assertTrue(s.warning().contains("BLOCKED") || s.warning().contains("阻断"));
    }

    @Test
    void hitWithBlockDisabledOnlyWarns() {
        LongTransactionPrecheck.Snapshot s = LongTransactionPrecheck.evaluate(
                List.of(trx("t1", "11", 40)), 3, false, false, null);
        assertEquals(LongTransactionPrecheck.WARN, s.status());
        assertTrue(s.hit());
        assertFalse(s.ddlBlocked(), "配置仅警告时不得阻断");
    }

    @Test
    void scenarioInducedHitIsNotBlocked() {
        // MDL 演练夹具本身就是预期长事务：状态 SCENARIO，继续执行采集真实等待证据
        LongTransactionPrecheck.Snapshot s = LongTransactionPrecheck.evaluate(
                List.of(trx("t1", "11", 5)), 3, true, true, null);
        assertEquals(LongTransactionPrecheck.SCENARIO, s.status());
        assertTrue(s.hit());
        assertFalse(s.ddlBlocked(), "演练夹具不能被预检拦截，否则拿不到 1205 证据");
        assertTrue(s.scenarioInduced());
    }

    @Test
    void queryErrorMeansUnavailableNotClean() {
        LongTransactionPrecheck.Snapshot s = LongTransactionPrecheck.evaluate(
                List.of(), 3, false, true, "errno=1142 SELECT command denied");
        assertEquals(LongTransactionPrecheck.UNAVAILABLE, s.status());
        assertFalse(s.hit());
        assertFalse(s.ddlBlocked());
        assertTrue(s.warning().contains("不可用"));
        assertTrue(s.transactions().isEmpty());
    }
}
