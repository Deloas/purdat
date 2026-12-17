package com.maz.rehearsal.common.model;

/** 来源标记：PASTE 或 FILE+相对路径+行号区间。 */
public record SourceMark(SourceType type, String file, Integer startLine, Integer endLine) {
    public static SourceMark paste() {
        return new SourceMark(SourceType.PASTE, "paste", null, null);
    }
}
