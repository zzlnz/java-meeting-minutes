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
}
