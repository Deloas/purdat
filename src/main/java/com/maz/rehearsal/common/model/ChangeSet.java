package com.maz.rehearsal.common.model;

import java.util.List;

/** 统一入口模型（规格 §0 决策 2、§1 签名）。 */
public record ChangeSet(
        List<StatementDraft> statements,
        TargetRef target,
        String baselineSchemaHash,
        String sqlMode,
        long seed,
        SourceMark source,
        String title,
        List<String> ignoredStatements,
        List<ParseIssue> globalIssues
) {
}
