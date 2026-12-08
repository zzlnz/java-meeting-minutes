package com.zhanshuihua.meeting.ai.controller;

import com.zhanshuihua.meeting.ai.asr.CloudTranscribeService;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.dto.AiLlmSettingsVO;
import com.zhanshuihua.meeting.ai.llm.LlmClient;
import com.zhanshuihua.meeting.ai.service.AiLlmSettingsService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("AiStatusController 双引擎状态暴露测试")
class AiStatusControllerTest {

    @Test
    @DisplayName("云端大模型搭配腾讯云 ASR 时如实返回双方云端状态与标签")
    @SuppressWarnings("unchecked")
    void returnsCloudLlmAndTencentAsrStatus() throws Exception {
        AiProperties props = new AiProperties();
        props.setEnabled(true);

        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.provider()).thenReturn("cloud");
        when(llmClient.model()).thenReturn("qwen-max");

        AiLlmSettingsService settingsService = mock(AiLlmSettingsService.class);
        AiLlmSettingsVO settingsVO = new AiLlmSettingsVO();
        settingsVO.setApiKeyConfigured(true);
        when(settingsService.get()).thenReturn(settingsVO);

        CloudTranscribeService cloudAsr = mock(CloudTranscribeService.class);
        when(cloudAsr.isCloudAsrActive()).thenReturn(true);
        when(cloudAsr.activeAsrProvider()).thenReturn("tencent");
        when(cloudAsr.activeAsrModel()).thenReturn("16k_zh-PY");
        when(cloudAsr.activeAsrLabel()).thenReturn("腾讯云 ASR · 中英粤");

        ObjectProvider<CloudTranscribeService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(cloudAsr);

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(
                new AiStatusController(props, llmClient, settingsService, provider)).build();

        mockMvc.perform(get("/api/ai/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.provider").value("cloud"))
                .andExpect(jsonPath("$.data.model").value("qwen-max"))
                .andExpect(jsonPath("$.data.cloud").value(true))
                .andExpect(jsonPath("$.data.apiKeyConfigured").value(true))
                .andExpect(jsonPath("$.data.asrCloud").value(true))
                .andExpect(jsonPath("$.data.asrProvider").value("tencent"))
                .andExpect(jsonPath("$.data.asrModel").value("16k_zh-PY"))
                .andExpect(jsonPath("$.data.asrLabel").value("腾讯云 ASR · 中英粤"));
    }

    @Test
    @DisplayName("本地 Ollama 且未开启云端 ASR 时返回本地 Whisper 与实时 Key 配置状态")
    @SuppressWarnings("unchecked")
    void returnsLocalOllamaAndWhisperStatus() throws Exception {
        AiProperties props = new AiProperties();
        props.setEnabled(true);
        props.getAsr().setProvider("whisper");
        props.getAsr().setModel("deepdml/faster-whisper-large-v3-turbo-ct2");

        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.provider()).thenReturn("ollama");
        when(llmClient.model()).thenReturn("qwen3.5:9b");

        AiLlmSettingsService settingsService = mock(AiLlmSettingsService.class);
        AiLlmSettingsVO settingsVO = new AiLlmSettingsVO();
        settingsVO.setApiKeyConfigured(true);
        when(settingsService.get()).thenReturn(settingsVO);

        ObjectProvider<CloudTranscribeService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(
                new AiStatusController(props, llmClient, settingsService, provider)).build();

        mockMvc.perform(get("/api/ai/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.provider").value("ollama"))
                .andExpect(jsonPath("$.data.model").value("qwen3.5:9b"))
                .andExpect(jsonPath("$.data.cloud").value(false))
                .andExpect(jsonPath("$.data.apiKeyConfigured").value(true))
                .andExpect(jsonPath("$.data.asrCloud").value(false))
                .andExpect(jsonPath("$.data.asrProvider").value("whisper"))
                .andExpect(jsonPath("$.data.asrLabel").value("本地 Whisper"));
    }
}
