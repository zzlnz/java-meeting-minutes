package com.zhanshuihua.meeting.ai.asr;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.common.BizException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 腾讯云语音识别 · 标准录音文件识别（CreateRecTask + DescribeTaskStatus，TC3-HMAC-SHA256）。
 *
 * 走 SourceType=1 本地 Base64 直传（单次上限 5MB，免 OSS）：
 * - 原生格式且 <= 4.5MB 直接提交，无需转码；
 * - 超大或非原生格式（如 webm）先经 ffmpeg 转为 16k 单声道 32kbps mp3，仍超限则按 15 分钟切片；
 * - 显式关闭说话人分离（SpeakerDiarization=0）并使用 16k_zh 基础引擎，匹配每月 10 小时免费额度；
 * - 任意失败均由上层 CloudTranscribeService 自动回退本地 Faster-Whisper。
 */
@Slf4j
@Component
public class TencentFlashAsrClient {

    private static final String HOST = "asr.tencentcloudapi.com";
    private static final String SERVICE = "asr";
    private static final String VERSION = "2019-06-14";
    private static final String CONTENT_TYPE_JSON_UTF8 = "application/json; charset=utf-8";
    private static final DateTimeFormatter UTC_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")
            .withZone(ZoneOffset.UTC);
    private static final Pattern LINE_TIME_PREFIX = Pattern.compile("^\\[[^\\]]+\\]\\s*", Pattern.MULTILINE);

    public static final Set<String> SUPPORTED_ENGINES = Set.of("16k_zh", "16k_zh-PY", "16k_en", "16k_ca");
    private static final String DEFAULT_ENGINE = "16k_zh";
    private static final long MAX_BASE64_BYTES = 4_500_000L;
    private static final int SEGMENT_SECONDS = 900;
    private static final long POLL_INTERVAL_MS = 1000L;
    private static final int MAX_HOTWORDS = 100;
    private static final int HOTWORD_WEIGHT = 10;
    private static final Set<String> DIRECT_EXTS = Set.of(
            "mp3", "wav", "m4a", "aac", "amr", "ogg", "flac");

    private final AiProperties props;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${ai.asr.tencent.secret-id:${AI_ASR_TENCENT_SECRET_ID:}}")
    private String secretId;

    @Value("${ai.asr.tencent.secret-key:${AI_ASR_TENCENT_SECRET_KEY:}}")
    private String secretKey;

    @Value("${ai.asr.tencent.engine-type:${AI_ASR_TENCENT_ENGINE_TYPE:16k_zh}}")
    private volatile String engineType;

    @Value("${ai.asr.tencent.hotwords:${AI_ASR_TENCENT_HOTWORDS:}}")
    private String configuredHotwords;

    @Value("${ai.asr.tencent.timeout-seconds:180}")
    private int timeoutSeconds;

    private volatile HttpClient httpClient;

    public TencentFlashAsrClient(AiProperties props) {
        this.props = props;
    }

    public boolean isConfigured() {
        return StringUtils.hasText(secretId) && StringUtils.hasText(secretKey);
    }

    public String engineType() {
        return normalizeEngine(engineType);
    }

    public static boolean isSupportedEngine(String engine) {
        if (!StringUtils.hasText(engine)) {
            return false;
        }
        return SUPPORTED_ENGINES.contains(canonicalizeEngine(engine));
    }

    public static String canonicalizeEngine(String engine) {
        if (!StringUtils.hasText(engine)) {
            return DEFAULT_ENGINE;
        }
        String trimmed = engine.trim();
        for (String candidate : SUPPORTED_ENGINES) {
            if (candidate.equalsIgnoreCase(trimmed)) {
                return candidate;
            }
        }
        return trimmed;
    }

    public static String engineLabel(String engine) {
        String key = canonicalizeEngine(engine);
        return switch (key) {
            case "16k_zh-PY" -> "中英粤";
            case "16k_en" -> "英语";
            case "16k_ca" -> "粤语";
            default -> "普通话";
        };
    }

    public void updateEngineType(String newEngineType) {
        String canonical = canonicalizeEngine(newEngineType);
        if (!SUPPORTED_ENGINES.contains(canonical)) {
            throw new BizException("不支持的语音识别引擎：" + newEngineType);
        }
        this.engineType = canonical;
    }

    private String normalizeEngine(String value) {
        String canonical = canonicalizeEngine(value);
        return SUPPORTED_ENGINES.contains(canonical) ? canonical : DEFAULT_ENGINE;
    }

    /**
     * 发送 1 秒 16kHz 单声道静音 WAV 验证腾讯云鉴权、网络及目标识别引擎可用性，不修改当前生效配置。
     */
    public long testConnection(String requestedEngine) throws Exception {
        if (!isConfigured()) {
            throw new BizException("腾讯云 ASR 未完整配置（缺少 SecretId / SecretKey）");
        }
        String engine = canonicalizeEngine(requestedEngine);
        if (!SUPPORTED_ENGINES.contains(engine)) {
            throw new BizException("不支持的语音识别引擎：" + requestedEngine);
        }
        byte[] wav = buildSilentWav16kMono(1000);
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("EngineModelType", engine);
        req.put("ChannelNum", 1);
        req.put("ResTextFormat", 2);
        req.put("SourceType", 1);
        req.put("Data", Base64.getEncoder().encodeToString(wav));
        req.put("DataLen", wav.length);
        req.put("SpeakerDiarization", 0);

        Map<String, Object> resp = callApi("CreateRecTask", req);
        Map<String, Object> data = extractData(resp);
        Object taskIdObj = data.get("TaskId");
        if (!(taskIdObj instanceof Number n)) {
            throw new BizException("腾讯云测试未返回 TaskId");
        }
        return n.longValue();
    }

    static byte[] buildSilentWav16kMono(int durationMs) {
        int sampleRate = 16000;
        int channels = 1;
        int bitsPerSample = 16;
        int safeMs = Math.max(1, durationMs);
        int dataSize = sampleRate * channels * (bitsPerSample / 8) * safeMs / 1000;
        ByteBuffer buf = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(36 + dataSize);
        buf.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        buf.put("fmt ".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(16);
        buf.putShort((short) 1);
        buf.putShort((short) channels);
        buf.putInt(sampleRate);
        buf.putInt(sampleRate * channels * (bitsPerSample / 8));
        buf.putShort((short) (channels * (bitsPerSample / 8)));
        buf.putShort((short) bitsPerSample);
        buf.put("data".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(dataSize);
        return buf.array();
    }

    public TranscribeResult transcribe(Path source, List<String> extraHotwords) throws Exception {
        if (!isConfigured()) {
            throw new BizException("腾讯云 ASR 未完整配置");
        }
        String hotwordList = buildHotwordList(configuredHotwords, extraHotwords);
        String engine = engineType();

        Path workDir = null;
        try {
            List<Path> parts;
            if (isDirectUploadable(source)) {
                parts = List.of(source);
            } else {
                workDir = Files.createTempDirectory("asr-tencent-");
                parts = prepareParts(source, workDir);
            }

            StringBuilder fullText = new StringBuilder();
            List<Map<String, Object>> allSegments = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                long offsetMs = (long) i * SEGMENT_SECONDS * 1000L;
                long taskId = submitTask(parts.get(i), engine, hotwordList);
                Map<String, Object> data = pollTask(taskId);
                parseTaskResult(data, offsetMs, fullText, allSegments);
            }
            String text = fullText.toString().trim();
            if (text.isEmpty()) {
                throw new BizException("腾讯云语音识别全文为空，请确认音频内包含清晰人声");
            }
            String segmentsJson = allSegments.isEmpty() ? null : objectMapper.writeValueAsString(allSegments);
            String modelLabel = "腾讯云 ASR · " + engineLabel(engine) + "（" + engine + "）";
            return new TranscribeResult(text, segmentsJson, modelLabel);
        } finally {
            if (workDir != null) {
                deleteQuietly(workDir);
            }
        }
    }

    private boolean isDirectUploadable(Path source) throws IOException {
        String name = source.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return DIRECT_EXTS.contains(ext) && Files.size(source) <= MAX_BASE64_BYTES;
    }

    private List<Path> prepareParts(Path source, Path workDir) throws Exception {
        Path compact = workDir.resolve("compact.mp3");
        Path logFile = workDir.resolve("ffmpeg.log");
        runFfmpeg(List.of(props.getAsr().getFfmpeg(), "-y", "-i", source.toString(),
                "-ar", "16000", "-ac", "1", "-b:a", "32k", compact.toString()), workDir, logFile);
        if (Files.size(compact) <= MAX_BASE64_BYTES) {
            return List.of(compact);
        }
        runFfmpeg(List.of(props.getAsr().getFfmpeg(), "-y", "-i", compact.toString(),
                "-f", "segment", "-segment_time", String.valueOf(SEGMENT_SECONDS),
                "-c", "copy", workDir.resolve("part%03d.mp3").toString()), workDir, logFile);
        try (Stream<Path> walk = Files.list(workDir)) {
            List<Path> parts = walk
                    .filter(p -> p.getFileName().toString().startsWith("part"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
            if (parts.isEmpty()) {
                throw new BizException("音频切片未产出分段");
            }
            return parts;
        }
    }

    private long submitTask(Path file, String engine, String hotwordList) throws Exception {
        byte[] bytes = Files.readAllBytes(file);
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("EngineModelType", engine);
        req.put("ChannelNum", 1);
        req.put("ResTextFormat", 2);
        req.put("SourceType", 1);
        req.put("Data", Base64.getEncoder().encodeToString(bytes));
        req.put("DataLen", bytes.length);
        req.put("SpeakerDiarization", 0);
        if (engine.startsWith("16k_zh") && StringUtils.hasText(hotwordList)) {
            req.put("HotwordList", hotwordList);
        }

        Map<String, Object> resp = callApi("CreateRecTask", req);
        Map<String, Object> data = extractData(resp);
        Object taskIdObj = data.get("TaskId");
        if (!(taskIdObj instanceof Number n)) {
            throw new BizException("腾讯云创建识别任务未返回 TaskId");
        }
        return n.longValue();
    }

    private Map<String, Object> pollTask(long taskId) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            Map<String, Object> resp = callApi("DescribeTaskStatus", Map.of("TaskId", taskId));
            Map<String, Object> data = extractData(resp);
            int status = data.get("Status") instanceof Number n ? n.intValue() : -1;
            if (status == 2) {
                return data;
            }
            if (status == 3) {
                throw new BizException("腾讯云语音识别任务失败：" + data.get("ErrorMsg"));
            }
            Thread.sleep(POLL_INTERVAL_MS);
        }
        throw new BizException("腾讯云语音识别等待超时（" + timeoutSeconds + "s）");
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> callApi(String action, Map<String, Object> body) throws Exception {
        String payload = objectMapper.writeValueAsString(body);
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
        long timestamp = Instant.now().getEpochSecond();
        String auth = buildAuthorization(secretId.trim(), secretKey.trim(), action, payload, timestamp);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://" + HOST + "/"))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", CONTENT_TYPE_JSON_UTF8)
                .header("Authorization", auth)
                .header("X-TC-Action", action)
                .header("X-TC-Version", VERSION)
                .header("X-TC-Timestamp", String.valueOf(timestamp))
                .POST(HttpRequest.BodyPublishers.ofByteArray(payloadBytes))
                .build();

        HttpResponse<String> response = http().send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new BizException("腾讯云接口 HTTP " + response.statusCode() + "：" + response.body());
        }
        Map<String, Object> resp = objectMapper.readValue(response.body(), Map.class);
        if (resp == null) {
            throw new BizException("腾讯云接口返回为空：" + action);
        }
        return resp;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> extractData(Map<String, Object> resp) {
        Object responseObj = resp == null ? null : resp.get("Response");
        if (!(responseObj instanceof Map<?, ?> response)) {
            throw new BizException("腾讯云接口返回格式异常：" + resp);
        }
        if (response.get("Error") instanceof Map<?, ?> err) {
            throw new BizException("腾讯云语音识别报错 " + err.get("Code") + "：" + err.get("Message"));
        }
        if (response.get("Data") instanceof Map<?, ?> data) {
            return (Map<String, Object>) data;
        }
        throw new BizException("腾讯云接口缺少 Data 字段");
    }

    static void parseTaskResult(Map<String, Object> data, long offsetMs,
                                StringBuilder outText, List<Map<String, Object>> outSegments) {
        if (data == null) {
            return;
        }
        boolean addedFromDetail = false;
        if (data.get("ResultDetail") instanceof List<?> details && !details.isEmpty()) {
            for (Object item : details) {
                if (!(item instanceof Map<?, ?> row)) {
                    continue;
                }
                Object raw = row.get("FinalSentence");
                if (raw == null) {
                    raw = row.get("SliceSentence");
                }
                String sentence = raw == null ? "" : String.valueOf(raw).trim();
                if (sentence.isEmpty()) {
                    continue;
                }
                addedFromDetail = true;
                outText.append(sentence);
                Map<String, Object> seg = new LinkedHashMap<>();
                seg.put("start", roundSeconds(number(row.get("StartMs")) + offsetMs));
                seg.put("end", roundSeconds(number(row.get("EndMs")) + offsetMs));
                seg.put("text", sentence);
                outSegments.add(seg);
            }
        }
        if (!addedFromDetail && data.get("Result") != null) {
            String stripped = LINE_TIME_PREFIX.matcher(String.valueOf(data.get("Result"))).replaceAll("")
                    .replace("\r", "").replace("\n", "").trim();
            if (!stripped.isEmpty()) {
                outText.append(stripped);
            }
        }
    }

    static String buildAuthorization(String secretId, String secretKey, String action,
                                     String payload, long timestampSeconds) {
        String date = UTC_DATE.format(Instant.ofEpochSecond(timestampSeconds));
        String canonicalHeaders = "content-type:application/json; charset=utf-8\n"
                + "host:" + HOST + "\n"
                + "x-tc-action:" + action.toLowerCase(Locale.ROOT) + "\n";
        String signedHeaders = "content-type;host;x-tc-action";
        String canonicalRequest = "POST\n/\n\n"
                + canonicalHeaders + "\n"
                + signedHeaders + "\n"
                + sha256Hex(payload);
        String credentialScope = date + "/" + SERVICE + "/tc3_request";
        String stringToSign = "TC3-HMAC-SHA256\n"
                + timestampSeconds + "\n"
                + credentialScope + "\n"
                + sha256Hex(canonicalRequest);

        byte[] kDate = hmacSha256(("TC3" + secretKey).getBytes(StandardCharsets.UTF_8), date);
        byte[] kService = hmacSha256(kDate, SERVICE);
        byte[] kSigning = hmacSha256(kService, "tc3_request");
        String signature = hex(hmacSha256(kSigning, stringToSign));
        return "TC3-HMAC-SHA256 Credential=" + secretId + "/" + credentialScope
                + ", SignedHeaders=" + signedHeaders
                + ", Signature=" + signature;
    }

    static String buildHotwordList(String configured, List<String> extraHotwords) {
        Set<String> words = new LinkedHashSet<>();
        collectHotwords(words, configured);
        if (extraHotwords != null) {
            for (String item : extraHotwords) {
                collectHotwords(words, item);
            }
        }
        if (words.isEmpty()) {
            return "";
        }
        List<String> entries = new ArrayList<>();
        for (String word : words) {
            entries.add(word + "|" + HOTWORD_WEIGHT);
            if (entries.size() >= MAX_HOTWORDS) {
                break;
            }
        }
        return String.join(",", entries);
    }

    private static void collectHotwords(Set<String> target, String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        for (String token : raw.split("[,，、;；\\s]+")) {
            String clean = token.replace("|", "").replace(",", "").trim();
            if (clean.length() >= 2 && clean.length() <= 10) {
                target.add(clean);
            }
        }
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return hex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new BizException("SHA256 计算失败：" + e.getMessage());
        }
    }

    private static byte[] hmacSha256(byte[] key, String msg) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(msg.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new BizException("HMAC-SHA256 计算失败：" + e.getMessage());
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static long number(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private static double roundSeconds(long ms) {
        return Math.round(ms / 10.0) / 100.0;
    }

    private void runFfmpeg(List<String> cmd, Path workDir, Path logFile) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(workDir.toFile());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
        Process process = pb.start();
        if (!process.waitFor(180, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new BizException("音频转码切片超时");
        }
        if (process.exitValue() != 0) {
            throw new BizException("音频转码切片失败");
        }
    }

    private HttpClient http() {
        HttpClient current = httpClient;
        if (current != null) {
            return current;
        }
        current = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        httpClient = current;
        return current;
    }

    private void deleteQuietly(Path dir) {
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 临时目录清理失败不影响主流程
                }
            });
        } catch (IOException ignored) {
            // ignore
        }
    }
}
