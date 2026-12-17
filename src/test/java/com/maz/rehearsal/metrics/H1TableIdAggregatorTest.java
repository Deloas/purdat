package com.maz.rehearsal.metrics;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * H1：分区表必须聚合 #p#/#sp# 全部 TABLE_ID，漏聚合会把 1340/1341/1343 误判。
 * fixture 取自《实验记录》S21_BEFORE/AFTER（125-137 行）：1340/1341/1342 → 1343/1344/1345。
 */
class H1TableIdAggregatorTest {

    private static H1TableIdAggregator.IdRow row(String name, String id) {
        return new H1TableIdAggregator.IdRow(name, id);
    }

    @Test
    void aggregatesAllPartitionRowsFromExperimentFixture() {
        H1TableIdAggregator.Aggregated before = H1TableIdAggregator.aggregate(List.of(
                row("exp1/tp2#p#p0", "1340"),
                row("exp1/tp2#p#p1", "1341"),
                row("exp1/tp2#p#p2", "1342")), 3);

        assertTrue(before.partitioned());
        assertTrue(before.complete());
        assertEquals(3, before.expectedCount());
        assertEquals(List.of("1340", "1341", "1342"), before.tableIds());
        assertEquals("1340,1341,1342", before.serialized());

        H1TableIdAggregator.Aggregated after = H1TableIdAggregator.aggregate(List.of(
                row("exp1/tp2#p#p0", "1343"),
                row("exp1/tp2#p#p1", "1344"),
                row("exp1/tp2#p#p2", "1345")), 3);

        // 所有分区 id 全变 → 重建硬证据（但不能据此区分 COPY/INPLACE）
        assertFalse(H1TableIdAggregator.sameIdSet(before, after));
    }

    @Test
    void sameIdSetIsOrderInsensitive() {
        H1TableIdAggregator.Aggregated a = H1TableIdAggregator.aggregate(List.of(
                row("db/t#p#p0", "1340"),
                row("db/t#p#p1", "1341"),
                row("db/t#p#p2", "1342")), 3);
        H1TableIdAggregator.Aggregated reordered = H1TableIdAggregator.aggregate(List.of(
                row("db/t#p#p2", "1342"),
                row("db/t#p#p0", "1340"),
                row("db/t#p#p1", "1341")), 3);
        assertTrue(H1TableIdAggregator.sameIdSet(a, reordered));
    }

    @Test
    void nonPartitionedTableUsesSingleBaseRow() {
        H1TableIdAggregator.Aggregated before =
                H1TableIdAggregator.aggregate(List.of(row("exp3/orders", "1068")), 0);
        assertFalse(before.partitioned());
        assertTrue(before.complete());
        assertEquals(1, before.expectedCount());
        assertEquals("1068", before.serialized());

        H1TableIdAggregator.Aggregated after =
                H1TableIdAggregator.aggregate(List.of(row("exp3/orders", "1068")), 0);
        assertTrue(H1TableIdAggregator.sameIdSet(before, after));
    }

    @Test
    void missingPartitionRowsMeansIncompleteAndNeverEqual() {
        // PARTITIONS 说有 3 个分区，但只采到 2 行 → 聚合不完整，判定层必须落 UNAVAILABLE
        H1TableIdAggregator.Aggregated incomplete = H1TableIdAggregator.aggregate(List.of(
                row("db/t#p#p0", "1340"),
                row("db/t#p#p1", "1341")), 3);
        assertFalse(incomplete.complete());

        H1TableIdAggregator.Aggregated complete = H1TableIdAggregator.aggregate(List.of(
                row("db/t#p#p0", "1340"),
                row("db/t#p#p1", "1341"),
                row("db/t#p#p2", "1342")), 3);
        assertFalse(H1TableIdAggregator.sameIdSet(incomplete, complete));
    }

    @Test
    void blankTableIdMakesAggregationIncomplete() {
        H1TableIdAggregator.Aggregated a =
                H1TableIdAggregator.aggregate(List.of(row("db/t", null)), 0);
        assertFalse(a.complete());
        assertFalse(H1TableIdAggregator.sameIdSet(a, a));
    }

    @Test
    void nullArgumentsAreNotEqual() {
        H1TableIdAggregator.Aggregated a =
                H1TableIdAggregator.aggregate(List.of(row("db/t", "1068")), 0);
        assertFalse(H1TableIdAggregator.sameIdSet(null, a));
        assertFalse(H1TableIdAggregator.sameIdSet(a, null));
    }
}
