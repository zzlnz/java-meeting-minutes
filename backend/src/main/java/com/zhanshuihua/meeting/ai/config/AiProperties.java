package com.zhanshuihua.meeting.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "ai")
public class AiProperties {

    /** 总开关：关掉后业务功能不受影响，只是生成任务会失败并提示手写纪要 */
    private boolean enabled = true;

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
    }

    @Data
    public static class Llm {
        /** ollama=本地；cloud=任意 OpenAI 兼容云端端点 */
        private String provider = "ollama";
        private String baseUrl = "http://127.0.0.1:11434";
        private String model = "qwen3.5:9b";
        /** 云端 API Key；本地 Ollama 留空 */
        private String apiKey = "";
        /** 云端是否要求 response_format=json_object；端点不支持时可关掉 */
        private boolean jsonMode = true;
        private int timeoutSeconds = 300;
        private int numCtx = 16384;
        private double temperature = 0.1;
        private int chunkSize = 1200;
        private int chunkOverlap = 100;
    }
}
