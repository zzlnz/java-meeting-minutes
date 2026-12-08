package com.zhanshuihua.meeting.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Data
@Component
@ConfigurationProperties(prefix = "ai")
public class AiProperties {

    /** 总开关：关掉后业务功能不受影响，只是生成任务会失败并提示手写纪要 */
    private boolean enabled = true;

    /**
     * ASR 同音字纠错表，元素形如「错词=正词」。
     * 词表来自实测（见 docs/AI纠错基线.md），不是凭印象写的。
     *
     * 不用 Map：Spring 宽松绑定会丢弃含中文的键（实测 23 条只剩 2 条），
     * 而列表按下标绑定，值里的中文不受影响。
     */
    private List<String> corrections = new ArrayList<>();

    private Asr asr = new Asr();
    private Llm llm = new Llm();

    @Data
    public static class Asr {
        private String provider = "whisper";   // whisper | mock
        private String python = System.getProperty("user.home") + "/asr-env/bin/python";
        private String script = "./asr/transcribe.py";
        private String model = "mlx-community/whisper-large-v3-turbo";
        private String language = "zh";
        private String ffmpeg = "ffmpeg";
        private String initialPrompt = "";
        private int timeoutSeconds = 600;
        private boolean forceLocal = false;
    }

    @Data
    public static class Llm {
        /** ollama=本地；cloud=任意 OpenAI 兼容云端端点 */
        private String provider = "ollama";
        private String baseUrl = "http://127.0.0.1:11434";
        private String model = "MiniCPM5-15B-A2.5B";
        /** 云端 API Key；本地 Ollama 留空 */
        private String apiKey = "";
        /** 云端是否要求 response_format=json_object；端点不支持时可关掉 */
        private boolean jsonMode = true;
        private int timeoutSeconds = 300;
        private int numCtx = 16384;
        private double temperature = 0.1;
        private int chunkSize = 4500;
        private int chunkOverlap = 200;
    }
}
