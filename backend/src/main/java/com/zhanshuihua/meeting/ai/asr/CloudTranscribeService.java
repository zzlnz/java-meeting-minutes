package com.zhanshuihua.meeting.ai.asr;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.common.BizException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * 云端听写（阿里百炼），失败自动回退本地引擎。
 *
 * 三个接口约束决定了这里的写法：
 * 1. 长音频异步接口只收公网 URL，本地文件只能走同步接口，而同步接口单次上限 5 分钟，
 *    因此先用 ffmpeg 切片再逐段提交，按段偏移拼回完整时间轴。
 * 2. 只有开启说话人分离才返回 output.sentences 数组，不开只给一句，分句预览会退化。
 * 3. 接口时间戳是毫秒，前端分句预览按秒渲染，落库前必须换算。
 *
 * 通过 ai.asr.cloud.enabled=true 开启；不要改 ai.asr.provider，
 * 本地引擎要留着做兜底。
 */
@Slf4j
@Service
@Primary
@ConditionalOnProperty(name = "ai.asr.cloud.enabled", havingValue = "true")
public class CloudTranscribeService implements TranscribeService {

    private static final String GENERATION_PATH = "/api/v1/services/aigc/multimodal-generation/generation";

    private final ObjectProvider<TranscribeService> engines;
    private final AiProperties props;
    private final ObjectProvider<TencentFlashAsrClient> tencentProvider;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${ai.asr.cloud.provider:${AI_ASR_CLOUD_PROVIDER:auto}}")
    private String cloudProvider;

    @Value("${ai.asr.cloud.base-url:https://dashscope.aliyuncs.com}")
    private String baseUrl;

    @Value("${ai.asr.cloud.api-key:${AI_ASR_API_KEY:}}")
    private String apiKey;

    @Value("${ai.asr.cloud.model:qwen-audio-3.1-asr-flash}")
    private String model;

    /** 同步接口上限 5 分钟，留 30 秒余量 */
    @Value("${ai.asr.cloud.segment-seconds:270}")
    private int segmentSeconds;

    @Value("${ai.asr.cloud.hotwords:}")
    private String hotwords;

    @Value("${ai.asr.cloud.timeout-seconds:180}")
    private int timeoutSeconds;

    @Value("${ai.asr.cloud.diarization:true}")
    private boolean diarization;

    private volatile RestClient restClient;

    public CloudTranscribeService(ObjectProvider<TranscribeService> engines, AiProperties props) {
        this(engines, props, null);
    }

    @Autowired
    public CloudTranscribeService(ObjectProvider<TranscribeService> engines,
                                  AiProperties props,
                                  ObjectProvider<TencentFlashAsrClient> tencentProvider) {
        this.engines = engines;
        this.props = props;
        this.tencentProvider = tencentProvider;
    }

    public boolean isCloudAsrActive() {
        return useTencentReady() || useDashscopeReady();
    }

    public String activeAsrProvider() {
        if (useTencentReady()) {
            return "tencent";
        }
        if (useDashscopeReady()) {
            return "dashscope";
        }
        return props.getAsr().getProvider();
    }

    public String activeAsrModel() {
        if (useTencentReady()) {
            return tencentProvider.getIfAvailable().engineType();
        }
        if (useDashscopeReady()) {
            return model;
        }
        return props.getAsr().getModel();
    }

    public String activeAsrLabel() {
        if (useTencentReady()) {
            return "腾讯云 ASR · " + TencentFlashAsrClient.engineLabel(tencentProvider.getIfAvailable().engineType());
        }
        if (useDashscopeReady()) {
            return "云端百炼 ASR";
        }
        if ("mock".equalsIgnoreCase(props.getAsr().getProvider())) {
            return "模拟转写";
        }
        if (isForceLocal()) {
            String langLabel = AsrEngineOptions.localLanguageLabel(props.getAsr().getLanguage());
            if (!langLabel.isEmpty()) {
                return "本地 Whisper · " + langLabel;
            }
        }
        return "本地 Whisper";
    }

    private boolean isForceLocal() {
        return props != null && props.getAsr() != null && props.getAsr().isForceLocal();
    }

    private boolean useTencentMode() {
        if (isForceLocal()) {
            return false;
        }
        TencentFlashAsrClient tencent = tencentProvider == null ? null : tencentProvider.getIfAvailable();
        String providerMode = cloudProvider == null ? "auto" : cloudProvider.trim().toLowerCase();
        return "tencent".equals(providerMode)
                || ("auto".equals(providerMode) && tencent != null && tencent.isConfigured());
    }

    private boolean useTencentReady() {
        TencentFlashAsrClient tencent = tencentProvider == null ? null : tencentProvider.getIfAvailable();
        return useTencentMode() && tencent != null && tencent.isConfigured();
    }

    private boolean useDashscopeReady() {
        return !isForceLocal() && !useTencentMode() && apiKey != null && !apiKey.isBlank();
    }

    @Override
    public String transcribe(String audioPath) {
        return transcribeDetail(audioPath).text();
    }

    @Override
    public TranscribeResult transcribeDetail(String audioPath) {
        return transcribeDetail(audioPath, List.of());
    }

    @Override
    public TranscribeResult transcribeDetail(String audioPath, List<String> hotwords) {
        Path source = Paths.get(audioPath).toAbsolutePath().normalize();
        if (!Files.exists(source)) {
            throw new BizException("音频文件不存在：" + audioPath);
        }
        if (isForceLocal()) {
            log.info("已切换为本地语音转写（language={}），直接使用本地引擎", props.getAsr().getLanguage());
            return local().transcribeDetail(audioPath);
        }
        TencentFlashAsrClient tencent = tencentProvider == null ? null : tencentProvider.getIfAvailable();
        if (useTencentMode()) {
            if (tencent == null || !tencent.isConfigured()) {
                log.warn("腾讯云 ASR 未完整配置，回退本地引擎");
                return local().transcribeDetail(audioPath);
            }
            long start = System.currentTimeMillis();
            try {
                TranscribeResult result = tencent.transcribe(source, hotwords);
                log.info("腾讯云听写完成，耗时 {}s，字数 {}",
                        (System.currentTimeMillis() - start) / 1000.0, result.text().length());
                return result;
            } catch (Exception e) {
                log.warn("腾讯云听写失败，回退本地引擎：{}", e.getMessage());
                return local().transcribeDetail(audioPath);
            }
        }

        if (apiKey == null || apiKey.isBlank()) {
            log.warn("云端听写未配置 API Key，直接使用本地引擎");
            return local().transcribeDetail(audioPath);
        }
        long start = System.currentTimeMillis();
        try {
            TranscribeResult result = cloud(source);
            log.info("云端听写完成，耗时 {}s，字数 {}",
                    (System.currentTimeMillis() - start) / 1000.0, result.text().length());
            return result;
        } catch (Exception e) {
            log.warn("云端听写失败，回退本地引擎：{}", e.getMessage());
            return local().transcribeDetail(audioPath);
        }
    }

    private TranscribeResult cloud(Path source) throws Exception {
        Path workDir = Files.createTempDirectory("asr-cloud-");
        try {
            List<Path> parts = slice(source, workDir);
            StringBuilder text = new StringBuilder();
            List<Map<String, Object>> segments = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                Map<String, Object> output = call(parts.get(i));
                text.append(string(output.get("text")));
                long offsetMs = (long) i * segmentSeconds * 1000L;
                for (Map<String, Object> sentence : extractSentences(output)) {
                    segments.add(toSegment(sentence, offsetMs));
                }
            }
            if (text.toString().isBlank()) {
                throw new BizException("云端听写结果为空，请检查录音是否有人声");
            }
            return new TranscribeResult(text.toString(), objectMapper.writeValueAsString(segments),
                    "云端百炼 ASR（" + model + "）");
        } finally {
            deleteQuietly(workDir);
        }
    }

    /** 一次 ffmpeg 调用切出全部分段，不必先探测时长 */
    private List<Path> slice(Path source, Path workDir) throws Exception {
        Path logFile = workDir.resolve("ffmpeg.log");
        run(List.of(props.getAsr().getFfmpeg(), "-y", "-i", source.toString(),
                "-ar", "16000", "-ac", "1", "-c:a", "libmp3lame",
                "-f", "segment", "-segment_time", String.valueOf(segmentSeconds),
                "-segment_format", "mp3", "-reset_timestamps", "1",
                workDir.resolve("part%03d.mp3").toString()), workDir, logFile, 180);

        try (Stream<Path> files = Files.list(workDir)) {
            List<Path> parts = files
                    .filter(p -> p.getFileName().toString().startsWith("part"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
            if (parts.isEmpty()) {
                throw new BizException("音频切片没有产出任何分段");
            }
            return parts;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> call(Path part) throws IOException {
        String dataUri = "data:audio/mpeg;base64,"
                + Base64.getEncoder().encodeToString(Files.readAllBytes(part));

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("format", "mp3");
        parameters.put("sample_rate", "16000");
        Map<String, Integer> vocabulary = parseHotwords(hotwords);
        if (!vocabulary.isEmpty()) {
            parameters.put("vocabulary", vocabulary);
        }
        if (diarization) {
            parameters.put("speaker_diarization_enabled", true);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("input", Map.of("messages", List.of(Map.of(
                "role", "user",
                "content", List.of(Map.of(
                        "type", "input_audio",
                        "input_audio", Map.of("data", dataUri)))))));
        body.put("parameters", parameters);

        Map<String, Object> response = client().post()
                .uri(GENERATION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-DashScope-SSE", "disable")
                .body(body)
                .retrieve()
                .body(Map.class);

        if (response == null || !(response.get("output") instanceof Map<?, ?> output)) {
            throw new BizException("云端听写返回为空：" + response);
        }
        return (Map<String, Object>) output;
    }

    private RestClient client() {
        RestClient current = restClient;
        if (current != null) {
            return current;
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) Duration.ofSeconds(10).toMillis());
        factory.setReadTimeout(timeoutSeconds * 1000);
        current = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("Authorization", "Bearer " + apiKey.trim())
                .build();
        restClient = current;
        return current;
    }

    private TranscribeService local() {
        return engines.stream()
                .filter(engine -> engine != this)
                .findFirst()
                .orElseThrow(() -> new BizException("没有可用的本地听写引擎"));
    }

    /** 热词权重取官方推荐值 4；权重过高会拖累其他词 */
    static Map<String, Integer> parseHotwords(String raw) {
        Map<String, Integer> vocabulary = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) {
            return vocabulary;
        }
        for (String word : raw.split("[,，、;；\\s]+")) {
            String trimmed = word.trim();
            if (!trimmed.isEmpty()) {
                vocabulary.put(trimmed, 4);
            }
        }
        return vocabulary;
    }

    /** 开了说话人分离才有 sentences 数组，否则退回单句 */
    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> extractSentences(Map<String, Object> output) {
        if (output.get("sentences") instanceof List<?> many && !many.isEmpty()) {
            return (List<Map<String, Object>>) many;
        }
        if (output.get("sentence") instanceof Map<?, ?> one) {
            return List.of((Map<String, Object>) one);
        }
        return List.of();
    }

    /** 毫秒转秒并加上分段偏移，字段名与本地 whisper 输出保持一致 */
    static Map<String, Object> toSegment(Map<String, Object> sentence, long offsetMs) {
        Map<String, Object> segment = new LinkedHashMap<>();
        segment.put("start", (number(sentence.get("begin_time")) + offsetMs) / 1000.0);
        segment.put("end", (number(sentence.get("end_time")) + offsetMs) / 1000.0);
        segment.put("text", string(sentence.get("text")));
        return segment;
    }

    private static long number(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private void run(List<String> cmd, Path workDir, Path logFile, int timeout) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(workDir.toFile());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
        Process process = pb.start();
        if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new BizException("音频切片超时（" + timeout + "s）");
        }
        if (process.exitValue() != 0) {
            throw new BizException("音频切片失败：" + tail(logFile));
        }
    }

    private String tail(Path logFile) {
        try {
            String log = Files.readString(logFile, StandardCharsets.UTF_8);
            return log.length() <= 800 ? log : log.substring(log.length() - 800);
        } catch (IOException e) {
            return "(无法读取日志)";
        }
    }

    private void deleteQuietly(Path dir) {
        try (Stream<Path> walk = Files.walk(dir)) {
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