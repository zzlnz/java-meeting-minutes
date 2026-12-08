package com.zhanshuihua.meeting.ai.asr;

import com.zhanshuihua.meeting.ai.config.AiProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("WhisperTranscribeService 与 AsrEngineOptions 本地语种和路径解析测试")
class WhisperTranscribeServiceTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("仅 zh 语种附加中文 initialPrompt，auto/en/yue 均不附加")
    void buildTranscribeCommandOnlyIncludesInitialPromptForZh() {
        AiProperties props = new AiProperties();
        props.getAsr().setPython("python");
        props.getAsr().setModel("deepdml/faster-whisper-large-v3-turbo-ct2");
        props.getAsr().setInitialPrompt("参会人：张三、李四、王五");

        WhisperTranscribeService service = new WhisperTranscribeService(props);
        Path script = Path.of("backend/asr/transcribe.py").toAbsolutePath();
        Path wav = tempDir.resolve("audio.wav");
        Path out = tempDir.resolve("out.json");

        assertTrue(WhisperTranscribeService.shouldUseInitialPrompt("zh"));
        assertFalse(WhisperTranscribeService.shouldUseInitialPrompt("auto"));
        assertFalse(WhisperTranscribeService.shouldUseInitialPrompt("en"));
        assertFalse(WhisperTranscribeService.shouldUseInitialPrompt("yue"));

        List<String> zhCmd = service.buildTranscribeCommand(script, wav, out, "zh");
        assertEquals(7, zhCmd.size());
        assertEquals("参会人：张三、李四、王五", zhCmd.get(6));

        for (String lang : List.of("auto", "en", "yue")) {
            List<String> cmd = service.buildTranscribeCommand(script, wav, out, lang);
            assertEquals(6, cmd.size(), "语种 " + lang + " 不应附加普通话 initialPrompt");
        }
    }

    @Test
    @DisplayName("resolveScriptPath 兼容 backend 目录、仓库根目录、绝对路径及缺失情况")
    void resolveScriptPathHandlesWorkingDirectories() throws Exception {
        Path repoRoot = tempDir.resolve("repo");
        Path backendDir = repoRoot.resolve("backend");
        Path scriptFile = backendDir.resolve("asr").resolve("transcribe.py");
        Files.createDirectories(scriptFile.getParent());
        Files.writeString(scriptFile, "# stub\n");

        assertEquals(scriptFile.normalize(),
                AsrEngineOptions.resolveScriptPath("./asr/transcribe.py", backendDir));
        assertEquals(scriptFile.normalize(),
                AsrEngineOptions.resolveScriptPath("./asr/transcribe.py", repoRoot));
        assertEquals(scriptFile.normalize(),
                AsrEngineOptions.resolveScriptPath(scriptFile.toString(), tempDir));
        assertNull(AsrEngineOptions.resolveScriptPath("./asr/missing.py", repoRoot));
        assertNull(AsrEngineOptions.resolveScriptPath("   ", repoRoot));
    }

    @Test
    @DisplayName("fromWhisperLanguage 正确映射各本地语种配置")
    void fromWhisperLanguageMapsAllVariants() {
        assertEquals("local_zh", AsrEngineOptions.fromWhisperLanguage("zh"));
        assertEquals("local_zh", AsrEngineOptions.fromWhisperLanguage("local_zh"));
        assertEquals("local_en", AsrEngineOptions.fromWhisperLanguage("EN"));
        assertEquals("local_yue", AsrEngineOptions.fromWhisperLanguage("yue"));
        assertEquals("local_auto", AsrEngineOptions.fromWhisperLanguage("auto"));
        assertEquals("local_auto", AsrEngineOptions.fromWhisperLanguage(""));
        assertEquals("local_auto", AsrEngineOptions.fromWhisperLanguage(null));
    }
}
