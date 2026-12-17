package com.maz.rehearsal.metrics;

/** SHOW BINARY LOG STATUS / SHOW MASTER STATUS 的位点。 */
public record BinlogPosition(String file, long position, String source) {

    /** 同文件位点差即 DDL 产生的 binlog 字节；跨文件返回 null（禁止用跨文件差值冒充）。 */
    public static Long deltaBytes(BinlogPosition before, BinlogPosition after) {
        if (before == null || after == null) {
            return null;
        }
        if (!before.file().equals(after.file())) {
            return null;
        }
        return Math.max(0L, after.position() - before.position());
    }
}
