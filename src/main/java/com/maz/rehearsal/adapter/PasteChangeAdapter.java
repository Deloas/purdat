package com.maz.rehearsal.adapter;

import com.maz.rehearsal.common.model.SourceRef;
import com.maz.rehearsal.common.model.SourceType;
import org.springframework.stereotype.Component;

import java.util.List;

/** 粘贴框适配器（VS-1 默认且唯一开放 UI 的入口）。 */
@Component
public class PasteChangeAdapter implements ChangeAdapter {

    private final ScriptParsingService parsingService;

    public PasteChangeAdapter(ScriptParsingService parsingService) {
        this.parsingService = parsingService;
    }

    @Override
    public SourceType type() {
        return SourceType.PASTE;
    }

    @Override
    public ExtractedScript extract(SourceRef ref) {
        if (ref == null || ref.pasteText() == null) {
            return new ExtractedScript(List.of(), List.of(),
                    List.of(new com.maz.rehearsal.common.model.ParseIssue("EMPTY_PASTE", "粘贴内容为空", null)));
        }
        return parsingService.parseText(ref.pasteText(), SourceType.PASTE, "paste");
    }
}
