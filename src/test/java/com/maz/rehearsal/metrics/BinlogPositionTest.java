package com.maz.rehearsal.metrics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * binlog 位点差：同文件才计字节，跨文件/null 一律 null，禁止拿跨文件差值冒充。
 */
class BinlogPositionTest {

    @Test
    void deltaWithinSameFileIsByteDifference() {
        BinlogPosition before = new BinlogPosition("binlog.000002", 6447690L, "MASTER");
        BinlogPosition after = new BinlogPosition("binlog.000002", 6447927L, "MASTER");
        assertEquals(237L, BinlogPosition.deltaBytes(before, after));
    }

    @Test
    void unchangedPositionYieldsZero() {
        BinlogPosition p = new BinlogPosition("binlog.000003", 157L, "MASTER");
        assertEquals(0L, BinlogPosition.deltaBytes(p, p));
    }

    @Test
    void negativeSkewClampsToZero() {
        BinlogPosition before = new BinlogPosition("binlog.000002", 500L, "MASTER");
        BinlogPosition after = new BinlogPosition("binlog.000002", 400L, "MASTER");
        assertEquals(0L, BinlogPosition.deltaBytes(before, after));
    }

    @Test
    void crossingBinlogFilesReturnsNull() {
        BinlogPosition before = new BinlogPosition("binlog.000002", 999999L, "MASTER");
        BinlogPosition after = new BinlogPosition("binlog.000003", 157L, "MASTER");
        assertNull(BinlogPosition.deltaBytes(before, after));
    }

    @Test
    void nullPositionsReturnNull() {
        BinlogPosition p = new BinlogPosition("binlog.000002", 1L, "MASTER");
        assertNull(BinlogPosition.deltaBytes(null, p));
        assertNull(BinlogPosition.deltaBytes(p, null));
        assertNull(BinlogPosition.deltaBytes(null, null));
    }
}
