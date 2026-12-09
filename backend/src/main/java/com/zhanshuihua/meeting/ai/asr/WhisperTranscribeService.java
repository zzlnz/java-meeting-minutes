package com.zhanshuihua.meeting.ai.asr;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.common.BizException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 真实本地转写：ffmpeg 转 16k 单声道 wav -> mlx-whisper（Apple Silicon）。
 * 关键参数 condition_on_previous_text=False，避免结尾重复幻觉。
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "ai.asr.provider", havingValue = "whisper")
public class WhisperTranscribeService implements TranscribeService {

    private final AiProperties props;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public String transcribe(String audioPath) {
        return transcribeDetail(audioPath).text();
    }

    @Override
    public TranscribeResult transcribeDetail(String audioPath) {
        Path source = Paths.get(audioPath).toAbsolutePath().normalize();
        if (!Files.exists(source)) {
            throw new BizException("音频文件不存在：" + audioPath);
        }
        Path scriptPath = AsrEngineOptions.resolveScriptPath(props.getAsr().getScript());
        if (scriptPath == null) {
            throw new BizException("转写脚本不存在：" + props.getAsr().getScript());
        }

        Path workDir = null;
        try {
            workDir = Files.createTempDirectory("asr-");
            Path wav = workDir.resolve("audio.wav");
            Path outJson = workDir.resolve("result.json");
            Path logFile = workDir.resolve("asr.log");

            run(List.of(props.getAsr().getFfmpeg(), "-y", "-i", source.toString(),
                    "-ar", "16000", "-ac", "1", "-c:a", "pcm_s16le", wav.toString()),
                    workDir, logFile, 120);

            String lang = (props.getAsr().getLanguage() == null || props.getAsr().getLanguage().isBlank())
                    ? "zh" : props.getAsr().getLanguage().trim();
            List<String> cmd = buildTranscribeCommand(scriptPath, wav, outJson, lang);
            run(cmd, workDir, logFile, props.getAsr().getTimeoutSeconds());

            @SuppressWarnings("unchecked")
            Map<String, Object> result = objectMapper.readValue(outJson.toFile(), Map.class);
            String text = String.valueOf(result.getOrDefault("text", "")).trim();
            if (text.isEmpty()) {
                throw new BizException("转写结果为空，请检查录音是否有人声");
            }
            log.info("whisper 转写完成，耗时 {}s，字数 {}", result.get("elapsed"), text.length());
            String segmentsJson = objectMapper.writeValueAsString(
                    result.getOrDefault("segments", java.util.List.of()));
            return new TranscribeResult(text, segmentsJson, formatModelLabel(lang, props.getAsr().getModel()));
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("本地转写失败：" + e.getMessage());
        } finally {
            deleteQuietly(workDir);
        }
    }

    static boolean shouldUseInitialPrompt(String lang) {
        return "zh".equalsIgnoreCase(lang);
    }

    List<String> buildTranscribeCommand(Path scriptPath, Path wav, Path outJson, String lang) {
        List<String> cmd = new ArrayList<>(List.of(
                props.getAsr().getPython(),
                scriptPath.toAbsolutePath().normalize().toString(),
                wav.toString(),
                outJson.toString(),
                props.getAsr().getModel(),
                lang
        ));
        if (shouldUseInitialPrompt(lang)
                && props.getAsr().getInitialPrompt() != null
                && !props.getAsr().getInitialPrompt().isBlank()) {
            cmd.add(props.getAsr().getInitialPrompt());
        }
        return cmd;
    }

    private String formatModelLabel(String lang, String rawModel) {
        String langLabel = AsrEngineOptions.localLanguageLabel(lang);
        String prefix = langLabel.isEmpty() ? "本地 Whisper" : "本地 Whisper · " + langLabel;
        if (!StringUtils.hasText(rawModel)) {
            return prefix;
        }
        String trimmed = rawModel.trim();
        int slash = trimmed.lastIndexOf('/');
        String shortName = slash >= 0 && slash < trimmed.length() - 1 ? trimmed.substring(slash + 1) : trimmed;
        return prefix + "（" + shortName + "）";
    }

    private void run(List<String> cmd, Path workDir, Path logFile, int timeoutSeconds) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(workDir.toFile());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));

        Process process = pb.start();
        boolean finished;
        try {
            finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new BizException("转写任务已终止");
        }
        if (!finished) {
            process.destroyForcibly();
            throw new BizException("转写进程超时（" + timeoutSeconds + "s）");
        }
        if (process.exitValue() != 0) {
            String tail = tail(logFile, 800);
            throw new BizException("转写命令失败：" + cmd.get(0) + "，日志：" + tail);
        }
    }

    private String tail(Path file, int maxChars) {
        try {
            String s = Files.readString(file, StandardCharsets.UTF_8);
            return s.length() <= maxChars ? s : s.substring(s.length() - maxChars);
        } catch (IOException e) {
            return "(无法读取日志)";
        }
    }

    private void deleteQuietly(Path dir) {
        if (dir == null) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 临时文件清理失败不影响主流程
                }
            });
        } catch (IOException ignored) {
            // ignore
        }
    }
}
