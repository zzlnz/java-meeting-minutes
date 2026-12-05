package com.zhanshuihua.meeting.ai.llm;

import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.service.AiLlmSettingsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 运行时路由：按当前配置选择本地 Ollama 或云端 OpenAI 兼容实现。
 * 前端保存设置后配置版本号变化，这里自动重建底层客户端，不需要重启应用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RuntimeLlmClient implements LlmClient {

    private final AiProperties props;
    private final AiLlmSettingsService settingsService;

    private volatile LlmClient delegate;
    private volatile long delegateVersion = Long.MIN_VALUE;

    @Override
    public String provider() {
        String p = props.getLlm().getProvider();
        return p == null ? "ollama" : p.trim().toLowerCase();
    }

    @Override
    public String model() {
        return props.getLlm().getModel();
    }

    @Override
    public LlmResponse chat(String systemPrompt, String userPrompt) {
        return delegate().chat(systemPrompt, userPrompt);
    }

    private LlmClient delegate() {
        long version = settingsService.version();
        LlmClient current = delegate;
        if (current != null && delegateVersion == version) {
            return current;
        }
        synchronized (this) {
            if (delegate == null || delegateVersion != version) {
                delegate = createDelegate();
                delegateVersion = version;
                log.info("AI 引擎已切换：provider={}, model={}", provider(), model());
            }
            return delegate;
        }
    }

    private LlmClient createDelegate() {
        if ("cloud".equals(provider())) {
            return new OpenAiCompatLlmClient(props);
        }
        return new OllamaLlmClient(props);
    }
}
