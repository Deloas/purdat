package com.maz.rehearsal.adapter;

import com.maz.rehearsal.common.model.ParseIssue;
import com.maz.rehearsal.common.model.StatementDraft;

import java.util.List;

/** 适配器产物：已编号的可执行语句 + 被忽略语句 + 全局解析问题。 */
public record ExtractedScript(
        List<StatementDraft> statements,
        List<String> ignoredStatements,
        List<ParseIssue> globalIssues
) {
    public long executableCount() {
        return statements.stream().filter(StatementDraft::executable).count();
    }
}
