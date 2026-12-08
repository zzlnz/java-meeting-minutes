package com.zhanshuihua.meeting.ai.asr;

/**
 * 转写结果：全文 + 分句时间戳 JSON（可能为空） + 实际执行转写的 ASR 模型标识。
 */
public record TranscribeResult(String text, String segmentsJson, String asrModel) {

    public TranscribeResult(String text, String segmentsJson) {
        this(text, segmentsJson, null);
    }
}
