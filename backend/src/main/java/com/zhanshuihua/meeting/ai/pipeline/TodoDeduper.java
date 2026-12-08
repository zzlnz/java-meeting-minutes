package com.zhanshuihua.meeting.ai.pipeline;

import com.zhanshuihua.meeting.common.TextSimilarity;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 待办近似去重：同一件事的不同措辞只留一条，保留信息更完整的那条。
 * 只做保守判定，各自含有对方没有信息的两条不合并——那属于摘要浓缩的职责。
 */
@Component
public class TodoDeduper {

    public List<TodoDraft> dedupe(List<TodoDraft> drafts) {
        List<TodoDraft> kept = new ArrayList<>();
        if (drafts == null) {
            return kept;
        }
        for (TodoDraft draft : drafts) {
            if (draft == null || draft.getContent() == null || draft.getContent().isBlank()) {
                continue;
            }
            int match = indexOfNearDuplicate(kept, draft.getContent());
            if (match < 0) {
                kept.add(draft);
            } else if (draft.getContent().trim().length() > kept.get(match).getContent().trim().length()) {
                kept.set(match, draft);
            }
        }
        return kept;
    }

    private int indexOfNearDuplicate(List<TodoDraft> kept, String content) {
        for (int i = 0; i < kept.size(); i++) {
            if (TextSimilarity.isNearDuplicate(kept.get(i).getContent(), content)) {
                return i;
            }
        }
        return -1;
    }
}