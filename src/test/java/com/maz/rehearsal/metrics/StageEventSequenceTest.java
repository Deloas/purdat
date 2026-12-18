package com.maz.rehearsal.metrics;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * VS-7 空 stage 缺陷修复的累积器单测：基线过滤、白名单过滤、EVENT_ID 去重排序，
 * 以及「DDL 期间轮询序列」与「事后 history_long 回读（负载下可能只剩尾部/为空）」的重叠合并。
 * 事件名与 ID 取自 2026-12-18 rh-dbg-stage 容器实测（sysbench 8 线程 + ALTER ... FORCE）。
 */
class StageEventSequenceTest {

    private static final String READ_PK = "stage/innodb/alter table (read PK and internal sort)";
    private static final String INSERT = "stage/innodb/alter table (insert)";
    private static final String MERGE = "stage/innodb/alter table (merge sort)";
    private static final String LOG_APPLY = "stage/innodb/alter table (log apply table)";
    private static final String COMMIT = "stage/sql/committing alter table to storage engine";
    private static final String GENERIC_STARTING = "stage/sql/starting";

    @Test
    void filtersByBaselineWhitelistAndOrdersByEventId() {
        StageEventSequence seq = new StageEventSequence(90L);

        seq.offer(72L, INSERT);                 // <= baseline：探测阶梯/基线前事件，丢
        seq.offer(91L, GENERIC_STARTING);       // 通用噪声不在白名单，丢
        seq.offer(94L, LOG_APPLY);
        seq.offer(93L, MERGE);
        seq.offer(95L, COMMIT);

        assertEquals(List.of(MERGE, LOG_APPLY, COMMIT), seq.names());
        assertEquals(3, seq.size());
    }

    @Test
    void duplicateEventIdsFromCurrentAndHistoryAreDeduped() {
        StageEventSequence seq = new StageEventSequence(0L);

        // 同一长 stage 在 current 连续 236 个 tick 出现（EVENT_ID 不变，TIMER_WAIT 增长）
        for (int tick = 0; tick < 236; tick++) {
            seq.offer(72L, INSERT);
        }
        // stage 结束后同一 EVENT_ID 又在 history 轮询中出现
        seq.offer(72L, INSERT);
        seq.offer(64L, READ_PK);

        assertEquals(List.of(READ_PK, INSERT), seq.names());
    }

    @Test
    void mergesLivePollSequenceWithPostHocHistoryLongWithoutDuplicates() {
        // DDL 期间旁路轮询拿到的完整序列（EVENT_ID 64-94）
        StageEventSequence seq = new StageEventSequence(60L);
        seq.offer(64L, READ_PK);
        seq.offer(72L, INSERT);
        seq.offer(88L, MERGE);
        seq.offer(94L, LOG_APPLY);

        // DDL 返回后 history_long 已被洪泛冲得只剩尾部 94（且夹杂被白名单过滤的通用 stage）
        for (EvidenceCollector.StageEventRow row : List.of(
                new EvidenceCollector.StageEventRow(94L, LOG_APPLY),
                new EvidenceCollector.StageEventRow(95L, "stage/sql/end"),
                new EvidenceCollector.StageEventRow(104L, GENERIC_STARTING))) {
            seq.offer(row.eventId(), row.name());
        }
        // 负载再大一些时事后源为空也不影响已累积序列
        // （调用方对空 List 不 offer，这里显式断言 names 仍完整）

        assertEquals(List.of(READ_PK, INSERT, MERGE, LOG_APPLY), seq.names());
        assertTrue(seq.names().contains(LOG_APPLY));
    }

    @Test
    void emptyAfterBothSourcesStillEmptyForHonestUnavailableVerdict() {
        // RH-20261218-0015 事故形态：轮询未启动/无捕获且 history_long 为空
        StageEventSequence seq = new StageEventSequence(100L);
        seq.offer(101L, GENERIC_STARTING); // 只有噪声

        assertTrue(seq.names().isEmpty());
    }
}
