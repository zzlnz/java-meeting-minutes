package com.zhanshuihua.meeting.ai.pipeline;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 长文本切块：优先在句号/问号/分号处切，块间保留一小段重叠，避免上下文断裂。
 */
@Component
public class TextChunker {

    private static final String STRONG_BOUNDARY = "。！？；\n";
    private static final String WEAK_BOUNDARY = "，、";

    public List<String> split(String text, int size, int overlap) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = text.replace("\r", "").trim();
        int chunkSize = Math.max(200, size);
        int overlapSize = Math.max(0, Math.min(overlap, chunkSize / 3));

        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < normalized.length()) {
            int end = Math.min(normalized.length(), start + chunkSize);
            if (end < normalized.length()) {
                int strong = lastIndexOfBoundary(normalized, end, start + chunkSize / 2, STRONG_BOUNDARY);
                if (strong > 0) {
                    end = strong + 1;
                } else {
                    int weak = lastIndexOfBoundary(normalized, end, start + chunkSize / 2, WEAK_BOUNDARY);
                    if (weak > 0) {
                        end = weak + 1;
                    }
                }
            }
            chunks.add(normalized.substring(start, end).trim());
            if (end >= normalized.length()) {
                break;
            }
            start = Math.max(start + 1, end - overlapSize);
        }
        return chunks;
    }

    private int lastIndexOfBoundary(String text, int from, int min, String boundaries) {
        for (int i = from - 1; i >= min; i--) {
            if (boundaries.indexOf(text.charAt(i)) >= 0) {
                return i;
            }
        }
        return -1;
    }
}
