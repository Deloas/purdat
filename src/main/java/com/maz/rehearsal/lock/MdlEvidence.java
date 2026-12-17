package com.maz.rehearsal.lock;

import java.util.List;

/**
 * MDL 锁等待演练证据（VS-2）：持有者、DDL 等待实测、旁路阻塞探针、p_s 采样与文字结论。
 * 全部字段来自真实执行；未采到的探针结果用 completed=false 表达，禁止补造。
 */
public record MdlEvidence(
        int targetSeq,
        String targetSchema,
        String targetTable,
        int lockWaitTimeoutS,
        long holderThreadId,
        String holdSql,
        Long trxAgeSecondsAtDdl,
        Integer errno,
        String sqlState,
        String messageRaw,
        long waitedClientMs,
        boolean lockWaitTimeout,
        String probeSql,
        boolean probeCompleted,
        Long probeObservedMs,
        String probeOutcome,
        int peakPendingMdl,
        List<Sample> samples,
        String conclusion
) {
    /** 一次 performance_schema.metadata_locks 采样。 */
    public record Sample(long tOffsetMs, int pending, int granted, String waitingThreadIds) {}
}
