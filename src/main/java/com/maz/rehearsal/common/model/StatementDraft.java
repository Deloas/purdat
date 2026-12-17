package com.maz.rehearsal.common.model;

import java.util.List;

/**
 * 浅解析产物（规格 §1 签名）。
 * kind 取 {@link com.maz.rehearsal.common.model.DdlType} 常量；
 * executable=false 表示 NON_DDL / 不支持的存储程序体，不进执行列表。
 */
public record StatementDraft(
        int seq,
        String rawSql,
        String kind,
        DbObject object,
        SourceMark source,
        ParseStatus parseStatus,
        List<ParseIssue> issues,
        int startLine,
        int endLine,
        boolean executable,
        boolean routineBody,
        boolean transactionControl
) {
}
