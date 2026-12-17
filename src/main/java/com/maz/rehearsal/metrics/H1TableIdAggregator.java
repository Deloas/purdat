package com.maz.rehearsal.metrics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * H1（实验 §4.2 / 产品 §3.6）：分区表必须聚合 NAME LIKE '库/表#p#%'（含 #sp#）的全部 TABLE_ID。
 * 漏聚合会把 1340/1341 误当 1343。本类是无 IO 的纯聚合，单测直接喂 fixture 行。
 */
public final class H1TableIdAggregator {

    private H1TableIdAggregator() {}

    public record IdRow(String name, String tableId) {}

    public record Aggregated(
            boolean partitioned,
            boolean complete,
            int expectedCount,
            List<String> tableIds,
            Map<String, String> byName,
            String serialized
    ) {}

    /**
     * @param rows            I_S.INNODB_TABLES 命中行（精确行 + #p# 前缀行，已由采集层查全）
     * @param partitionCount  I_S.PARTITIONS 中 PARTITION_NAME 非空的行数；0 表示非分区表
     */
    public static Aggregated aggregate(List<IdRow> rows, int partitionCount) {
        Map<String, String> byName = new LinkedHashMap<>();
        for (IdRow r : rows) {
            byName.put(r.name(), r.tableId());
        }
        List<String> ids = new ArrayList<>(byName.values());
        boolean partitioned = partitionCount > 0;
        int expected = partitioned ? partitionCount : 1;
        // 非分区表：恰好 1 个基表行；分区表：每个分区（含子分区行名仍带 #p#）各一行
        boolean complete = ids.size() == expected && ids.stream().noneMatch(v -> v == null || v.isBlank());
        // null TABLE_ID 是 H1 的核心场景（查不到值）：序列化为 "null" 留证，complete=false 交判定层落
        // UNAVAILABLE；不能用 List.copyOf（对 null 元素 NPE）把整个编排跑崩。
        String serialized = String.join(",", ids);
        return new Aggregated(partitioned, complete, expected,
                java.util.Collections.unmodifiableList(ids), byName, serialized);
    }

    /** 前后聚合集合是否一致（顺序无关），用于 TABLE_ID 相等判定。 */
    public static boolean sameIdSet(Aggregated before, Aggregated after) {
        if (before == null || after == null || !before.complete() || !after.complete()) {
            return false;
        }
        return before.tableIds().size() == after.tableIds().size()
                && before.tableIds().containsAll(after.tableIds());
    }
}
