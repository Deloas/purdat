package com.maz.rehearsal.metrics;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * 目标 DDL 线程的 stage 证据有序序列：按线程内单调的 EVENT_ID 去重合并多个采集源
 * （DDL 期间旁路轮询的 events_stages_current / events_stages_history，以及事后
 * events_stages_history_long 回读）。
 *
 * <p>根因背景（debug-workload-empty-stage.md，2026-12-18 实测）：sysbench 洪泛下全局
 * 环形表 events_stages_history_long（默认 10000 槽）在 DDL 执行期间就会把目标线程的
 * 判别 stage 覆盖，事后按 THREAD_ID+EVENT_ID 读到空。因此证据必须在 DDL 进行中实时累积，
 * 本类只负责合并/过滤/排序，不碰 JDBC，便于单测覆盖重复轮询与多源重叠。</p>
 */
public final class StageEventSequence {

    private final long baselineEventId;
    private final TreeMap<Long, String> events = new TreeMap<>();

    public StageEventSequence(long baselineEventId) {
        this.baselineEventId = baselineEventId;
    }

    public long baselineEventId() {
        return baselineEventId;
    }

    /**
     * 接收一条 stage 事件。EVENT_ID 必须在线程内单调（与 history_long 同一 ID 空间）；
     * 早于基线（探测阶梯/证据查询自身产生的 stage）与非 DDL 证据白名单的事件丢弃。
     * 同一 EVENT_ID 被 current/history/history_long 重复上报时只保留一条。
     */
    public void offer(long eventId, String name) {
        if (eventId <= baselineEventId || !EvidenceCollector.isDdlEvidenceStage(name)) {
            return;
        }
        events.putIfAbsent(eventId, name);
    }

    /** 按 EVENT_ID 升序返回去重后的 stage 名（判层只依赖名字包含关系）。 */
    public List<String> names() {
        return new ArrayList<>(events.values());
    }

    public int size() {
        return events.size();
    }
}
