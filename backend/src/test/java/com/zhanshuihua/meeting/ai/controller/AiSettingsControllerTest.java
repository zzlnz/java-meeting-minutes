package com.zhanshuihua.meeting.ai.controller;

import com.zhanshuihua.meeting.ai.dto.AiAsrTestVO;
import com.zhanshuihua.meeting.ai.dto.AiLlmSettingsForm;
import com.zhanshuihua.meeting.ai.dto.AiLlmTestVO;
import com.zhanshuihua.meeting.ai.service.AiLlmSettingsService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("AiSettingsController 链接测试接口测试")
class AiSettingsControllerTest {

    @Test
    @DisplayName("POST /api/ai/settings/test 返回大模型与 ASR 联合测试结果")
    void testReturnsLlmAndAsrResults() throws Exception {
        AiLlmSettingsService service = mock(AiLlmSettingsService.class);
        AiAsrTestVO asr = new AiAsrTestVO();
        asr.setSuccess(true);
        asr.setMessage("连接成功");
        asr.setProvider("tencent");
        asr.setEngineType("16k_zh-PY");
        asr.setLabel("腾讯云 ASR · 中英粤");
        asr.setLatencyMs(120);
        asr.setDetail("TaskId=998877");

        AiLlmTestVO vo = new AiLlmTestVO();
        vo.setSuccess(true);
        vo.setMessage("连接成功");
        vo.setProvider("ollama");
        vo.setModel("MiniCPM5-15B-A2.5B");
        vo.setLatencyMs(340);
        vo.setAsr(asr);

        when(service.test(any(AiLlmSettingsForm.class), eq(1L))).thenReturn(vo);

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new AiSettingsController(service)).build();
        mockMvc.perform(post("/api/ai/settings/test")
                        .param("operatorId", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"ollama\",\"localModel\":\"MiniCPM5-15B-A2.5B\",\"asrEngineType\":\"16k_zh-PY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.success").value(true))
                .andExpect(jsonPath("$.data.model").value("MiniCPM5-15B-A2.5B"))
                .andExpect(jsonPath("$.data.asr.success").value(true))
                .andExpect(jsonPath("$.data.asr.engineType").value("16k_zh-PY"))
                .andExpect(jsonPath("$.data.asr.detail").value("TaskId=998877"));
    }

    @Test
    @DisplayName("POST /api/ai/settings/test-asr 支持单独测试语音转写语种")
    void testAsrReturnsDedicatedResult() throws Exception {
        AiLlmSettingsService service = mock(AiLlmSettingsService.class);
        AiAsrTestVO asr = new AiAsrTestVO();
        asr.setSuccess(true);
        asr.setMessage("本地环境就绪");
        asr.setProvider("whisper");
        asr.setEngineType("local_yue");
        asr.setLabel("本地 Whisper · 粤语");
        asr.setLatencyMs(85);
        asr.setDetail("python / ffmpeg / faster_whisper 正常");

        when(service.testAsr(any(), eq(1L))).thenReturn(asr);

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new AiSettingsController(service)).build();
        mockMvc.perform(post("/api/ai/settings/test-asr")
                        .param("operatorId", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"asrEngineType\":\"local_yue\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.success").value(true))
                .andExpect(jsonPath("$.data.provider").value("whisper"))
                .andExpect(jsonPath("$.data.engineType").value("local_yue"))
                .andExpect(jsonPath("$.data.label").value("本地 Whisper · 粤语"));
    }
}
