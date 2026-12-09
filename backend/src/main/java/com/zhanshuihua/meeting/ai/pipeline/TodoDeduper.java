package com.zhanshuihua.meeting.ai.pipeline;

import com.zhanshuihua.meeting.common.TextSimilarity;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 待办近似去重：同一件事的不同措辞只留一条，保留信息更完整的那条并互补合并字段。
 * 只做保守判定，各自含有对方没有信息的两条不合并——那属于摘要浓缩的职责。
 */
@Component
public class TodoDeduper {

    public List<TodoDraft> dedupe(List<TodoDraft> drafts) {
        return dedupe(drafts, List.of());
    }

    public List<TodoDraft> dedupe(List<TodoDraft> drafts, Collection<String> knownNames) {
        List<TodoDraft> kept = new ArrayList<>();
        if (drafts == null) {
            return kept;
        }
        Set<String> names = new LinkedHashSet<>();
        if (knownNames != null) {
            knownNames.stream().filter(n -> n != null && !n.isBlank()).forEach(names::add);
        }
        for (TodoDraft draft : drafts) {
            if (draft != null && draft.getAssigneeName() != null && !draft.getAssigneeName().isBlank()) {
                names.add(draft.getAssigneeName().trim());
            }
        }
        for (TodoDraft draft : drafts) {
            if (draft == null || draft.getContent() == null || draft.getContent().isBlank()) {
                continue;
            }
            int match = indexOfNearDuplicate(kept, draft, names);
            if (match < 0) {
                kept.add(draft);
            } else {
                kept.set(match, merge(kept.get(match), draft));
            }
        }
        return kept;
    }

    private int indexOfNearDuplicate(List<TodoDraft> kept, TodoDraft candidate, Collection<String> names) {
        for (int i = 0; i < kept.size(); i++) {
            TodoDraft existing = kept.get(i);
            boolean bothAssignedDifferent = existing.getAssigneeId() != null
                    && candidate.getAssigneeId() != null
                    && !Objects.equals(existing.getAssigneeId(), candidate.getAssigneeId());
            boolean dup = bothAssignedDifferent
                    ? TextSimilarity.isNearDuplicate(existing.getContent(), candidate.getContent())
                    : TextSimilarity.isNearDuplicate(existing.getContent(), candidate.getContent(), names);
            if (dup) {
                return i;
            }
        }
        return -1;
    }

    private TodoDraft merge(TodoDraft existing, TodoDraft incoming) {
        boolean incomingLonger = incoming.getContent().trim().length() > existing.getContent().trim().length();
        TodoDraft primary = incomingLonger ? incoming : existing;
        TodoDraft secondary = incomingLonger ? existing : incoming;

        if (primary.getAssigneeId() == null && secondary.getAssigneeId() != null) {
            primary.setAssigneeId(secondary.getAssigneeId());
            primary.setAssigneeName(secondary.getAssigneeName());
        } else if ((primary.getAssigneeName() == null || primary.getAssigneeName().isBlank())
                && secondary.getAssigneeName() != null && !secondary.getAssigneeName().isBlank()) {
            primary.setAssigneeName(secondary.getAssigneeName());
        }
        if (primary.getDueTime() == null && secondary.getDueTime() != null) {
            primary.setDueTime(secondary.getDueTime());
        }
        if ((primary.getQuote() == null || primary.getQuote().isBlank())
                && secondary.getQuote() != null && !secondary.getQuote().isBlank()) {
            primary.setQuote(secondary.getQuote());
        }
        if ((primary.getSourceFile() == null || primary.getSourceFile().isBlank())
                && secondary.getSourceFile() != null && !secondary.getSourceFile().isBlank()) {
            primary.setSourceFile(secondary.getSourceFile());
        }
        if (priorityRank(secondary.getPriority()) > priorityRank(primary.getPriority())) {
            primary.setPriority(secondary.getPriority());
        }
        if (secondary.getConfidence() != null && (primary.getConfidence() == null
                || secondary.getConfidence().compareTo(primary.getConfidence()) > 0)) {
            primary.setConfidence(secondary.getConfidence());
        }
        return primary;
    }

    private int priorityRank(String priority) {
        if ("HIGH".equalsIgnoreCase(priority)) {
            return 3;
        }
        if ("NORMAL".equalsIgnoreCase(priority)) {
            return 2;
        }
        if ("LOW".equalsIgnoreCase(priority)) {
            return 1;
        }
        return 0;
    }
}