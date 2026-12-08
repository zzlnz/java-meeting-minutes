package com.zhanshuihua.meeting.ai.asr;

import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.common.BizException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TencentFlashAsrClientTest {

    @TempDir
    Path tempDir;

    @Test
    void 生成确定的TC3签名请求头() {
        String auth1 = TencentFlashAsrClient.buildAuthorization(
                "sid-test", "skey-test", "CreateRecTask", "{\"TaskId\":1}", 1700000000L);
        String auth2 = TencentFlashAsrClient.buildAuthorization(
                "sid-test", "skey-test", "CreateRecTask", "{\"TaskId\":1}", 1700000000L);

        assertEquals(auth1, auth2);
        assertTrue(auth1.startsWith("TC3-HMAC-SHA256 Credential=sid-test/2023-11-14/asr/tc3_request, "));
        assertTrue(auth1.contains("SignedHeaders=content-type;host;x-tc-action, Signature="));
    }

    @Test
    void 合并去重并过滤非法和超长热词() {
        String hotwords = TencentFlashAsrClient.buildHotwordList(
                "王五，测试用例|8，联调, 一",
                List.of("张三", "王五", "这是一个超过十个汉字的超级长热词过滤掉"));

        assertEquals("王五|10,测试用例8|10,联调|10,张三|10", hotwords);
    }

    @Test
    void 从ResultDetail解析全文与分段偏移时间轴() {
        Map<String, Object> data = Map.of(
                "Status", 2,
                "ResultDetail", List.of(
                        Map.of("StartMs", 0, "EndMs", 2340, "FinalSentence", "大家好。"),
                        Map.of("StartMs", 2500, "EndMs", 5120, "FinalSentence", "现在开会。")));

        StringBuilder outText = new StringBuilder();
        List<Map<String, Object>> outSegments = new ArrayList<>();
        TencentFlashAsrClient.parseTaskResult(data, 900_000L, outText, outSegments);

        assertEquals("大家好。现在开会。", outText.toString());
        assertEquals(2, outSegments.size());
        assertEquals(900.0, (double) outSegments.get(0).get("start"), 0.001);
        assertEquals(902.34, (double) outSegments.get(0).get("end"), 0.001);
        assertEquals(905.12, (double) outSegments.get(1).get("end"), 0.001);
    }

    @Test
    void 缺少ResultDetail时兜底剥离Result时间头() {
        Map<String, Object> data = Map.of(
                "Status", 2,
                "Result", "[0:0.000,0:3.200]  第一句。\n[0:3.500,0:6.100]  第二句。");

        StringBuilder outText = new StringBuilder();
        List<Map<String, Object>> outSegments = new ArrayList<>();
        TencentFlashAsrClient.parseTaskResult(data, 0L, outText, outSegments);

        assertEquals("第一句。第二句。", outText.toString());
        assertTrue(outSegments.isEmpty());
    }

    @Test
    void 返回Error字段时抛出异常触发本地兜底() {
        Map<String, Object> resp = Map.of("Response", Map.of(
                "Error", Map.of("Code", "AuthFailure.SignatureFailure", "Message", "bad sig")));

        BizException ex = assertThrows(BizException.class,
                () -> TencentFlashAsrClient.extractData(resp));

        assertTrue(ex.getMessage().contains("AuthFailure.SignatureFailure"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void 腾讯云失败时自动回退本地引擎() throws Exception {
        Path audio = tempDir.resolve("test.mp3");
        Files.write(audio, new byte[]{1, 2, 3});

        TranscribeService localEngine = mock(TranscribeService.class);
        when(localEngine.transcribeDetail(audio.toString()))
                .thenReturn(new TranscribeResult("本地兜底转写", "[]", "本地 Whisper · 自动（faster-whisper-large-v3-turbo-ct2）"));

        ObjectProvider<TranscribeService> engines = mock(ObjectProvider.class);
        when(engines.stream()).thenAnswer(inv -> Stream.of(localEngine));

        TencentFlashAsrClient tencentClient = mock(TencentFlashAsrClient.class);
        when(tencentClient.isConfigured()).thenReturn(true);
        when(tencentClient.transcribe(any(Path.class), anyList()))
                .thenThrow(new BizException("模拟网络超时"));

        ObjectProvider<TencentFlashAsrClient> tencentProvider = mock(ObjectProvider.class);
        when(tencentProvider.getIfAvailable()).thenReturn(tencentClient);

        CloudTranscribeService service = new CloudTranscribeService(engines, new AiProperties(), tencentProvider);
        ReflectionTestUtils.setField(service, "cloudProvider", "tencent");

        TranscribeResult result = service.transcribeDetail(audio.toString(), List.of("张三"));

        assertEquals("本地兜底转写", result.text());
        assertEquals("本地 Whisper · 自动（faster-whisper-large-v3-turbo-ct2）", result.asrModel());
    }

    @Test
    void 支持16k_zh_PY等多语种引擎校验与运行时热切换() {
        assertTrue(TencentFlashAsrClient.isSupportedEngine("16k_zh"));
        assertTrue(TencentFlashAsrClient.isSupportedEngine("16k_zh-PY"));
        assertTrue(TencentFlashAsrClient.isSupportedEngine("16k_zh-py"));
        assertTrue(TencentFlashAsrClient.isSupportedEngine("16k_en"));
        assertTrue(TencentFlashAsrClient.isSupportedEngine("16k_ca"));
        assertEquals("中英粤", TencentFlashAsrClient.engineLabel("16k_zh-py"));
        assertEquals("英语", TencentFlashAsrClient.engineLabel("16k_en"));
        assertEquals("粤语", TencentFlashAsrClient.engineLabel("16k_ca"));

        TencentFlashAsrClient client = new TencentFlashAsrClient(new AiProperties());
        client.updateEngineType("16k_zh-py");
        assertEquals("16k_zh-PY", client.engineType());

        BizException ex = assertThrows(BizException.class, () -> client.updateEngineType("invalid_engine"));
        assertTrue(ex.getMessage().contains("不支持的语音识别引擎"));
    }

    @Test
    void 生成标准16k单声道静音WAV并校验腾讯云连通测试不修改当前引擎() throws Exception {
        byte[] wav = TencentFlashAsrClient.buildSilentWav16kMono(1000);
        assertEquals(32044, wav.length);
        assertEquals('R', wav[0]);
        assertEquals('I', wav[1]);
        assertEquals('F', wav[2]);
        assertEquals('F', wav[3]);
        assertEquals('W', wav[8]);
        assertEquals('A', wav[9]);
        assertEquals('V', wav[10]);
        assertEquals('E', wav[11]);

        TencentFlashAsrClient client = spy(new TencentFlashAsrClient(new AiProperties()));
        assertThrows(BizException.class, () -> client.testConnection("16k_zh-PY"));

        ReflectionTestUtils.setField(client, "secretId", "sid-test");
        ReflectionTestUtils.setField(client, "secretKey", "skey-test");
        ReflectionTestUtils.setField(client, "engineType", "16k_zh");

        doReturn(Map.of("Response", Map.of("Data", Map.of("TaskId", 123456L))))
                .when(client).callApi(eq("CreateRecTask"), any());

        long taskId = client.testConnection("16k_zh-py");
        assertEquals(123456L, taskId);
        assertEquals("16k_zh", client.engineType());
    }

    @Test
    @SuppressWarnings("unchecked")
    void 切到本地Whisper语种时跳过腾讯云并更新状态标签() throws Exception {
        Path audio = tempDir.resolve("local.mp3");
        Files.write(audio, new byte[]{1, 2, 3});

        TranscribeService localEngine = mock(TranscribeService.class);
        when(localEngine.transcribeDetail(audio.toString()))
                .thenReturn(new TranscribeResult("本地粤语转写", "[]", "本地 Whisper · 粤语（faster-whisper-large-v3-turbo-ct2）"));
        ObjectProvider<TranscribeService> engines = mock(ObjectProvider.class);
        when(engines.stream()).thenAnswer(inv -> Stream.of(localEngine));

        TencentFlashAsrClient tencentClient = mock(TencentFlashAsrClient.class);
        when(tencentClient.isConfigured()).thenReturn(true);
        ObjectProvider<TencentFlashAsrClient> tencentProvider = mock(ObjectProvider.class);
        when(tencentProvider.getIfAvailable()).thenReturn(tencentClient);

        AiProperties props = new AiProperties();
        props.getAsr().setForceLocal(true);
        props.getAsr().setLanguage("yue");
        CloudTranscribeService service = new CloudTranscribeService(engines, props, tencentProvider);
        ReflectionTestUtils.setField(service, "cloudProvider", "tencent");

        assertFalse(service.isCloudAsrActive());
        assertEquals("whisper", service.activeAsrProvider());
        assertEquals("本地 Whisper · 粤语", service.activeAsrLabel());

        TranscribeResult result = service.transcribeDetail(audio.toString(), List.of("张三"));
        assertEquals("本地粤语转写", result.text());
        assertEquals("本地 Whisper · 粤语（faster-whisper-large-v3-turbo-ct2）", result.asrModel());
        verify(tencentClient, never()).transcribe(any(Path.class), anyList());
    }
}
