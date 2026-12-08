package com.zhanshuihua.meeting.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.asr.TencentFlashAsrClient;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.dto.AiAsrTestVO;
import com.zhanshuihua.meeting.ai.dto.AiLlmSettingsForm;
import com.zhanshuihua.meeting.ai.dto.AiLlmSettingsVO;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("AiLlmSettingsService 语音识别引擎热切换与持久化测试")
class AiLlmSettingsServiceTest {

    @TempDir
    Path tempDir;

    private AiProperties aiProperties;
    private TencentFlashAsrClient tencentClient;
    private SysUserMapper userMapper;
    private AiLlmSettingsService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        aiProperties = new AiProperties();
        tencentClient = new TencentFlashAsrClient(aiProperties);
        userMapper = mock(SysUserMapper.class);

        SysUser admin = new SysUser();
        admin.setId(1L);
        admin.setRole("ADMIN");
        admin.setStatus(1);
        when(userMapper.selectById(1L)).thenReturn(admin);

        ObjectProvider<TencentFlashAsrClient> tencentProvider = mock(ObjectProvider.class);
        when(tencentProvider.getIfAvailable()).thenReturn(tencentClient);

        service = new AiLlmSettingsService(aiProperties, userMapper, new ObjectMapper(), tencentProvider);
        ReflectionTestUtils.setField(service, "settingsFile", tempDir.resolve("llm-config.json").toString());
        service.init();
    }

    @Test
    @DisplayName("保存 16k_zh-PY 后立即热更新腾讯云客户端并持久化重载")
    @SuppressWarnings("unchecked")
    void saveAndReloadAsrEngineType() {
        AiLlmSettingsForm form = new AiLlmSettingsForm();
        form.setProvider("ollama");
        form.setLocalBaseUrl("http://127.0.0.1:11434");
        form.setLocalModel("qwen3.5:9b");
        form.setAsrEngineType("16k_zh-py");

        AiLlmSettingsVO saved = service.save(form, 1L);
        assertEquals("16k_zh-PY", saved.getAsrEngineType());
        assertEquals("16k_zh-PY", tencentClient.engineType());

        TencentFlashAsrClient freshClient = new TencentFlashAsrClient(aiProperties);
        ObjectProvider<TencentFlashAsrClient> freshProvider = mock(ObjectProvider.class);
        when(freshProvider.getIfAvailable()).thenReturn(freshClient);
        AiLlmSettingsService reloaded = new AiLlmSettingsService(
                aiProperties, userMapper, new ObjectMapper(), freshProvider);
        ReflectionTestUtils.setField(reloaded, "settingsFile", tempDir.resolve("llm-config.json").toString());
        reloaded.init();

        assertEquals("16k_zh-PY", reloaded.get().getAsrEngineType());
        assertEquals("16k_zh-PY", freshClient.engineType());
    }

    @Test
    @DisplayName("传入不支持的语音识别引擎返回业务异常")
    void rejectUnsupportedAsrEngine() {
        AiLlmSettingsForm form = new AiLlmSettingsForm();
        form.setProvider("ollama");
        form.setAsrEngineType("99k_unknown");

        BizException ex = assertThrows(BizException.class, () -> service.save(form, 1L));
        assertTrue(ex.getMessage().contains("不支持的语音识别引擎"));
    }

    @Test
    @DisplayName("默认本地模型为 MiniCPM5-15B-A2.5B")
    void defaultLocalModelIsMiniCpm5() {
        AiLlmSettingsVO vo = service.get();
        assertEquals("MiniCPM5-15B-A2.5B", vo.getLocalModel());
        assertEquals("MiniCPM5-15B-A2.5B", aiProperties.getLlm().getModel());
    }

    @Test
    @DisplayName("切换本地 Whisper 语种选项后热更新并可切回腾讯云 ASR")
    @SuppressWarnings("unchecked")
    void saveAndReloadLocalAsrLanguageOption() {
        AiLlmSettingsForm form = new AiLlmSettingsForm();
        form.setProvider("ollama");
        form.setLocalBaseUrl("http://127.0.0.1:11434");
        form.setLocalModel("MiniCPM5-15B-A2.5B");
        form.setAsrEngineType("local_yue");

        AiLlmSettingsVO saved = service.save(form, 1L);
        assertEquals("local_yue", saved.getAsrEngineType());
        assertTrue(aiProperties.getAsr().isForceLocal());
        assertEquals("yue", aiProperties.getAsr().getLanguage());

        AiProperties reloadedProps = new AiProperties();
        TencentFlashAsrClient freshClient = new TencentFlashAsrClient(reloadedProps);
        ObjectProvider<TencentFlashAsrClient> freshProvider = mock(ObjectProvider.class);
        when(freshProvider.getIfAvailable()).thenReturn(freshClient);
        AiLlmSettingsService reloaded = new AiLlmSettingsService(
                reloadedProps, userMapper, new ObjectMapper(), freshProvider);
        ReflectionTestUtils.setField(reloaded, "settingsFile", tempDir.resolve("llm-config.json").toString());
        reloaded.init();

        assertEquals("local_yue", reloaded.get().getAsrEngineType());
        assertTrue(reloadedProps.getAsr().isForceLocal());
        assertEquals("yue", reloadedProps.getAsr().getLanguage());

        AiLlmSettingsForm backToCloud = new AiLlmSettingsForm();
        backToCloud.setProvider("ollama");
        backToCloud.setAsrEngineType("16k_zh-PY");
        reloaded.save(backToCloud, 1L);
        assertFalse(reloadedProps.getAsr().isForceLocal());
        assertEquals("16k_zh-PY", freshClient.engineType());
    }

    @Test
    @DisplayName("单独测试腾讯云 ASR 连通性及本地模拟转写状态")
    @SuppressWarnings("unchecked")
    void testAsrTencentAndLocalMock() throws Exception {
        AiLlmSettingsForm form = new AiLlmSettingsForm();
        form.setAsrEngineType("16k_zh-PY");

        // 未配置密钥时应返回明确失败信息而非抛出未捕获异常
        AiAsrTestVO unconfigured = service.testAsr(form, 1L);
        assertFalse(unconfigured.isSuccess());
        assertTrue(unconfigured.getMessage().contains("SecretId"));

        // 腾讯云 client mock 成功时返回 TaskId 且不改写现有配置
        TencentFlashAsrClient mockTencent = mock(TencentFlashAsrClient.class);
        when(mockTencent.isConfigured()).thenReturn(true);
        when(mockTencent.engineType()).thenReturn("16k_zh");
        when(mockTencent.testConnection("16k_zh-PY")).thenReturn(556677L);
        ObjectProvider<TencentFlashAsrClient> mockProvider = mock(ObjectProvider.class);
        when(mockProvider.getIfAvailable()).thenReturn(mockTencent);
        AiLlmSettingsService serviceWithMock = new AiLlmSettingsService(
                aiProperties, userMapper, new ObjectMapper(), mockProvider);
        ReflectionTestUtils.setField(serviceWithMock, "settingsFile", tempDir.resolve("llm-config-2.json").toString());
        serviceWithMock.init();

        AiAsrTestVO cloudOk = serviceWithMock.testAsr(form, 1L);
        assertTrue(cloudOk.isSuccess());
        assertEquals("tencent", cloudOk.getProvider());
        assertEquals("16k_zh-PY", cloudOk.getEngineType());
        assertEquals("TaskId=556677", cloudOk.getDetail());

        // 本地 mock 模式应直接就绪
        aiProperties.getAsr().setProvider("mock");
        AiLlmSettingsForm localForm = new AiLlmSettingsForm();
        localForm.setAsrEngineType("local_auto");
        AiAsrTestVO localOk = serviceWithMock.testAsr(localForm, 1L);
        assertTrue(localOk.isSuccess());
        assertEquals("mock", localOk.getProvider());
        assertEquals("local_auto", localOk.getEngineType());
    }

    @Test
    @DisplayName("无持久化配置文件且配置 forceLocal=true 时保留本地语种配置")
    @SuppressWarnings("unchecked")
    void initPreservesForceLocalWhenSettingsFileMissing() {
        AiProperties localProps = new AiProperties();
        localProps.getAsr().setForceLocal(true);
        localProps.getAsr().setLanguage("yue");
        TencentFlashAsrClient client = new TencentFlashAsrClient(localProps);
        ObjectProvider<TencentFlashAsrClient> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(client);

        AiLlmSettingsService freshService = new AiLlmSettingsService(
                localProps, userMapper, new ObjectMapper(), provider);
        ReflectionTestUtils.setField(freshService, "settingsFile",
                tempDir.resolve("non-existent-config.json").toString());
        freshService.init();

        assertTrue(localProps.getAsr().isForceLocal());
        assertEquals("yue", localProps.getAsr().getLanguage());
        assertEquals("local_yue", freshService.get().getAsrEngineType());
    }

    @Test
    @DisplayName("runProbe 子进程超时时在限定时间内返回超时提示而不阻塞")
    void runProbeTimesOutWithoutBlocking() {
        boolean isWindows = System.getProperty("os.name", "")
                .toLowerCase(Locale.ROOT).contains("win");
        List<String> cmd = isWindows
                ? List.of("cmd", "/c", "ping", "-n", "6", "127.0.0.1")
                : List.of("sleep", "5");

        long startMs = System.currentTimeMillis();
        String result = service.runProbe(cmd, 1);
        long elapsedMs = System.currentTimeMillis() - startMs;

        assertEquals("检测超时（1s）", result);
        assertTrue(elapsedMs < 4000, "超时探测耗时过长：" + elapsedMs + "ms");
    }
}
