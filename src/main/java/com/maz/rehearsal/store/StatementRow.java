package com.maz.rehearsal.store;

/** change_statement 读取行（编排执行时按 seq 取回持久化语句）。 */
public record StatementRow(
        long id,
        int seq,
        String rawSql,
        String stmtHash,
        String objectSchema,
        String objectName,
        String ddlType,
        String parseStatus,
        String parseDetail,
        String sourceFile,
        Integer sourceLine,
        String reversibleClass
) {
}
