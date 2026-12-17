package com.maz.rehearsal.common.model;

import java.nio.file.Path;

/** 适配器输入：粘贴文本或文件/目录引用（规格 §1 SourceRef）。 */
public record SourceRef(SourceType type, String pasteText, Path path) {
    public static SourceRef paste(String text) {
        return new SourceRef(SourceType.PASTE, text, null);
    }

    public static SourceRef file(Path path) {
        return new SourceRef(SourceType.FILE, null, path);
    }
}
