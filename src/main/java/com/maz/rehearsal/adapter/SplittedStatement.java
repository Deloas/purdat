package com.maz.rehearsal.adapter;

/** 切分器产物：语句文本 + 1-based 行号区间 + 原始偏移（规格 §8.2）。 */
public record SplittedStatement(
        String text,
        int startLine,
        int endLine,
        int startOffset,
        int endOffset,
        String sourceFile
) {
}
