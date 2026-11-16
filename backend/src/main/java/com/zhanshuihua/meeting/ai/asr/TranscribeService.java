package com.zhanshuihua.meeting.ai.asr;

/**
 * 转写适配器：S3 先用 Mock，S4 换成 WhisperCliTranscriber，接口不变。
 */
public interface TranscribeService {

    /**
     * @param audioPath 相对路径，例如 uploads/xxx.mp3
     * @return 转写全文
     */
    String transcribe(String audioPath);

    /**
     * 带分句时间戳的转写；默认实现不带时间戳，便于 Mock。
     */
    default TranscribeResult transcribeDetail(String audioPath) {
        return new TranscribeResult(transcribe(audioPath), null);
    }
}
