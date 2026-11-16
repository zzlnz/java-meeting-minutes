package com.zhanshuihua.meeting.ai.asr;

/**
 * 转写结果：全文 + 分句时间戳 JSON（可能为空）。
 */
public record TranscribeResult(String text, String segmentsJson) {
}
