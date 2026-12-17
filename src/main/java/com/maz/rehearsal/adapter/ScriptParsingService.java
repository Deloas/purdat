package com.maz.rehearsal.adapter;

import com.maz.rehearsal.common.model.ParseIssue;
import com.maz.rehearsal.common.model.SourceMark;
import com.maz.rehearsal.common.model.SourceType;
import com.maz.rehearsal.common.model.StatementDraft;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 切分 → 分类 → 装配带 seq 的 StatementDraft（规格 §8.1 三层）。
 * seq 只分配给可执行 DDL；NON_DDL 进 ignoredStatements（预览中列出）。
 */
@Service
public class ScriptParsingService {

    private final SqlScriptSplitter splitter;
    private final MysqlClassifier classifier;

    public ScriptParsingService(SqlScriptSplitter splitter, MysqlClassifier classifier) {
        this.splitter = splitter;
        this.classifier = classifier;
    }

    public ExtractedScript parseText(String text, SourceType sourceType, String sourceFile) {
        List<SplittedStatement> parts = splitter.split(text, sourceFile);
        List<StatementDraft> drafts = new ArrayList<>();
        List<String> ignored = new ArrayList<>();
        List<ParseIssue> globalIssues = new ArrayList<>();

        int seq = 0;
        for (SplittedStatement part : parts) {
            Classification c = classifier.classify(part.text());
            SourceMark mark = new SourceMark(sourceType, sourceFile, part.startLine(), part.endLine());
            if (!c.executable()) {
                ignored.add("[L" + part.startLine() + "] " + oneLine(part.text()));
                continue;
            }
            seq++;
            drafts.add(new StatementDraft(
                    seq,
                    part.text(),
                    c.kind(),
                    c.object(),
                    mark,
                    c.status(),
                    c.issues(),
                    part.startLine(),
                    part.endLine(),
                    true,
                    c.routineBody(),
                    c.transactionControl()
            ));
        }
        return new ExtractedScript(drafts, ignored, globalIssues);
    }

    private static String oneLine(String sql) {
        String s = sql.replaceAll("\\s+", " ").trim();
        return s.length() > 160 ? s.substring(0, 160) + "..." : s;
    }
}
