package com.maz.rehearsal.clone;

import java.util.List;

/** 克隆落地后的实测统计与校验结果（体积必须落地后查 I_S，禁止预估值）。 */
public record CloneStats(
        long rowsCloned,
        long dataBytes,
        long indexBytes,
        boolean countMatch,
        Boolean checksumMatch,
        String checksumSource,
        String checksumClone,
        List<TableCloneStat> tables
) {
    public record TableCloneStat(String schema, String table, long sourceRows, long cloneRows,
                                 String sourceChecksum, String cloneChecksum,
                                 long dataBytes, long indexBytes) {}
}
