package com.maz.rehearsal.lock;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MDL 场景结论文案分支单测：
 * 1205 超时 / 非超时 / 探针被阻塞 / 探针快速返回，以及「不引入 sysbench」的范围声明。
 */
class MdlConclusionTest {

    @Test
    void lockWaitTimeout1205Wording() {
        String c = MdlLockScenario.conclude(3, 3012L, true, 1205, 2,
                false, 2003L, "旁路 SELECT 在 2s 语句超时内未返回");
        assertTrue(c.contains("3012"), "必须带真实等待毫秒: " + c);
        assertTrue(c.contains("lock_wait_timeout=3s"));
        assertTrue(c.contains("触发 lock wait timeout"));
        assertTrue(c.contains("1205"));
        // SQLSTATE 不得写死：MDL 超时在 MySQL 8.0 实测为 40001，与行锁等待的 HY000 不同
        assertFalse(c.contains("HY000"), "文案不得写死 SQLSTATE，必须以采集值为准");
        assertTrue(c.contains("PENDING MDL 请求峰值 2"));
    }

    @Test
    void nonTimeoutWordingDoesNotClaimTimeout() {
        String c = MdlLockScenario.conclude(5, 120L, false, 0, 1,
                true, 120L, "ok");
        assertTrue(c.contains("未触发 1205 超时"));
    }

    @Test
    void blockedProbeStatesQueueEffect() {
        String outcome = "旁路 SELECT 在 2s 语句超时内未返回（实测等待 2003ms）：errno=3024";
        String c = MdlLockScenario.conclude(3, 3005L, true, 1205, 3,
                false, 2003L, outcome);
        assertTrue(c.contains("队列后面的普通查询会被一并阻塞"), "必须有队列阻塞的文字结论: " + c);
        assertTrue(c.contains("3024"), "必须保留探针真实错误: " + c);
    }

    @Test
    void completedProbeReportsObservedMsWithoutFabricatedBlock() {
        String c = MdlLockScenario.conclude(3, 3001L, true, 1205, 1,
                true, 842L, "旁路 SELECT 在 842ms 内返回");
        assertTrue(c.contains("探针在 842ms 内返回"));
        assertTrue(c.contains("未实测到后续查询阻塞"));
    }

    @Test
    void conclusionDeclaresNoSysbenchThisRound() {
        String c = MdlLockScenario.conclude(3, 3001L, true, 1205, 1,
                false, 2000L, "blocked");
        assertTrue(c.contains("sysbench/QPS"), "必须声明本场景未引入 sysbench/QPS 负载，防止范围蔓延");
    }
}
