package com.zhanshuihua.meeting.ai.asr;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * 演示用的假转写：ai.asr.provider=mock 时生效。
 * 用途：没有 ASR 环境时也能把后续 AI 链路演完。
 */
@Service
@ConditionalOnProperty(name = "ai.asr.provider", havingValue = "mock", matchIfMissing = true)
public class MockTranscribeService implements TranscribeService {

    private static final String SAMPLE = """
            今天主要过一下登录模块的进度。张三，前端页面联调现在到什么程度了？
            页面基本做完了，接口对接还差验证码那块，下周一之前能联调完。
            行，那下周一之前必须给我一个能演示的版本。李四，接口文档呢？
            写了一半，还差待办模块的接口，下周二之前补齐。
            另外定一下，登录鉴权统一用 JWT，不用 Session。王五，测试用例按 JWT 方案更新，下周三之前给我。
            好。还有个事，纪要要不要加个导出 PDF？
            先不做，本期只做网页查看。
            那我这边顺带把登录失败的提示文案也改一下，下周一一起给你。
            """;

    @Override
    public String transcribe(String audioPath) {
        return SAMPLE;
    }

    @Override
    public TranscribeResult transcribeDetail(String audioPath) {
        return new TranscribeResult(transcribe(audioPath), null, "模拟转写（mock）");
    }
}
