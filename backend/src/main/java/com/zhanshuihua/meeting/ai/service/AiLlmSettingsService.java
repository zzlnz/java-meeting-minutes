package com.zhanshuihua.meeting.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.asr.AsrEngineOptions;
import com.zhanshuihua.meeting.ai.asr.TencentFlashAsrClient;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.dto.AiAsrTestVO;
import com.zhanshuihua.meeting.ai.dto.AiLlmSettingsForm;
import com.zhanshuihua.meeting.ai.dto.AiLlmSettingsVO;
import com.zhanshuihua.meeting.ai.dto.AiLlmTestVO;
import com.zhanshuihua.meeting.ai.llm.LlmClient;
import com.zhanshuihua.meeting.ai.llm.OllamaLlmClient;
import com.zhanshuihua.meeting.ai.llm.OpenAiCompatLlmClient;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * AI 引擎设置：本地 Ollama 与云端 OpenAI 兼容端点双套配置。
 * 配置保存在本机 JSON 文件（默认 ~/.meeting-ai/llm-config.json），
 * 前端保存后立即生效；API Key 只写不读，接口只返回掩码。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiLlmSettingsService {

    private static final String DEFAULT_LOCAL_URL = "http://127.0.0.1:11434";
    private static final String DEFAULT_LOCAL_MODEL = "MiniCPM5-15B-A2.5B";
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AiProperties aiProperties;
    private final SysUserMapper userMapper;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<TencentFlashAsrClient> tencentAsrProvider;

    @Value("${ai.llm.settings-file:${user.home}/.meeting-ai/llm-config.json}")
    private String settingsFile;

    private final AtomicLong version = new AtomicLong();
    private volatile Snapshot current;

    private record Snapshot(String provider,
                            String localBaseUrl,
                            String localModel,
                            String cloudBaseUrl,
                            String cloudModel,
                            String cloudApiKey,
                            boolean jsonMode,
                            String asrEngineType,
                            String updatedAt) {
    }

    /** 配置文件结构，便于人工排查；Key 为明文，文件权限设为 600 */
    @Data
    public static class Stored {
        private String provider;
        private String localBaseUrl;
        private String localModel;
        private String cloudBaseUrl;
        private String cloudModel;
        private String cloudApiKey;
        private Boolean jsonMode = true;
        private String asrEngineType;
        private String updatedAt;
    }

    /** RuntimeLlmClient 用版本号判断是否需要重建底层客户端 */
    public long version() {
        return version.get();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        try {
            load();
        } catch (Exception e) {
            log.warn("AI 引擎配置读取失败，继续使用 application.yml/.env：{}", e.getMessage());
            current = snapshotFromProperties();
            apply(current);
        }
    }

    public AiLlmSettingsVO get() {
        Snapshot s = current == null ? snapshotFromProperties() : current;
        return toVO(s);
    }

    public AiLlmSettingsVO save(AiLlmSettingsForm form, Long operatorId) {
        assertAdmin(operatorId);
        Snapshot base = current == null ? snapshotFromProperties() : current;
        Snapshot next = merge(form, base);
        validate(next);
        persist(next);
        current = next;
        apply(next);
        log.info("AI 引擎配置已更新：provider={}, model={}", next.provider(),
                "cloud".equals(next.provider()) ? next.cloudModel() : next.localModel());
        return toVO(next);
    }

    /**
     * 用当前表单（未保存）真实请求一次模型，验证地址、模型和 Key。
     * 失败也返回正常 Result，由前端显示红色提示。
     */
    public AiLlmTestVO test(AiLlmSettingsForm form, Long operatorId) {
        assertAdmin(operatorId);
        Snapshot base = current == null ? snapshotFromProperties() : current;
        Snapshot candidate = merge(form, base);
        validate(candidate);

        AiProperties temp = new AiProperties();
        AiProperties.Llm llm = temp.getLlm();
        llm.setProvider(candidate.provider());
        llm.setBaseUrl("cloud".equals(candidate.provider())
                ? candidate.cloudBaseUrl() : candidate.localBaseUrl());
        llm.setModel("cloud".equals(candidate.provider())
                ? candidate.cloudModel() : candidate.localModel());
        llm.setApiKey("cloud".equals(candidate.provider()) ? candidate.cloudApiKey() : "");
        llm.setJsonMode(candidate.jsonMode());
        llm.setTimeoutSeconds(60);

        LlmClient client = "cloud".equals(candidate.provider())
                ? new OpenAiCompatLlmClient(temp)
                : new OllamaLlmClient(temp);

        AiLlmTestVO vo = new AiLlmTestVO();
        vo.setProvider(candidate.provider());
        vo.setModel(llm.getModel());
        try {
            LlmClient.LlmResponse response = client.chat(
                    "你是连通性测试助手，只输出 JSON。",
                    "请只输出 {\"ok\":true}");
            vo.setSuccess(true);
            vo.setMessage("连接成功");
            vo.setLatencyMs(response.getLatencyMs());
            vo.setPromptTokens(response.getPromptTokens());
            vo.setOutputTokens(response.getOutputTokens());
            vo.setSample(shorten(response.getContent(), 80));
        } catch (Exception e) {
            vo.setSuccess(false);
            vo.setMessage(e.getMessage() == null ? "连接失败" : e.getMessage());
        }
        vo.setAsr(runAsrTest(candidate.asrEngineType()));
        return vo;
    }

    /**
     * 单独测试语音转写语种连接（腾讯云 ASR 真实探测或本地 Whisper 环境检查），不依赖云端 LLM Key。
     */
    public AiAsrTestVO testAsr(AiLlmSettingsForm form, Long operatorId) {
        assertAdmin(operatorId);
        Snapshot base = current == null ? snapshotFromProperties() : current;
        String engine = (form != null && StringUtils.hasText(form.getAsrEngineType()))
                ? AsrEngineOptions.canonicalize(form.getAsrEngineType())
                : firstNonBlank(base.asrEngineType(), defaultAsrEngine());
        if (!AsrEngineOptions.isSupported(engine)) {
            throw new BizException("不支持的语音识别引擎：" + engine);
        }
        return runAsrTest(engine);
    }

    private AiAsrTestVO runAsrTest(String engine) {
        String canonical = AsrEngineOptions.canonicalize(engine);
        if (AsrEngineOptions.isLocalEngine(canonical)) {
            return testLocalAsr(canonical);
        }
        return testTencentAsr(canonical);
    }

    private AiAsrTestVO testTencentAsr(String engine) {
        AiAsrTestVO vo = new AiAsrTestVO();
        vo.setProvider("tencent");
        vo.setEngineType(engine);
        vo.setLabel(AsrEngineOptions.engineLabel(engine));
        long start = System.currentTimeMillis();
        TencentFlashAsrClient tencent = tencentAsrProvider == null ? null : tencentAsrProvider.getIfAvailable();
        if (tencent == null || !tencent.isConfigured()) {
            vo.setSuccess(false);
            vo.setMessage("腾讯云 ASR 未配置 SecretId / SecretKey");
            vo.setLatencyMs(System.currentTimeMillis() - start);
            return vo;
        }
        try {
            long taskId = tencent.testConnection(engine);
            vo.setSuccess(true);
            vo.setMessage("连接成功");
            vo.setDetail("TaskId=" + taskId);
        } catch (Exception e) {
            vo.setSuccess(false);
            vo.setMessage(e.getMessage() == null ? "连接失败" : e.getMessage());
        }
        vo.setLatencyMs(System.currentTimeMillis() - start);
        return vo;
    }

    private AiAsrTestVO testLocalAsr(String engine) {
        AiAsrTestVO vo = new AiAsrTestVO();
        AiProperties.Asr asrProps = aiProperties.getAsr();
        String provider = asrProps == null || !StringUtils.hasText(asrProps.getProvider())
                ? "whisper" : asrProps.getProvider().trim();
        vo.setProvider(provider);
        vo.setEngineType(engine);
        vo.setLabel(AsrEngineOptions.engineLabel(engine));
        long start = System.currentTimeMillis();

        if ("mock".equalsIgnoreCase(provider)) {
            vo.setSuccess(true);
            vo.setMessage("模拟转写已就绪");
            vo.setLabel("模拟转写");
            vo.setLatencyMs(System.currentTimeMillis() - start);
            return vo;
        }

        String python = asrProps == null ? "" : firstNonBlank(asrProps.getPython(), "python");
        String script = asrProps == null ? "" : firstNonBlank(asrProps.getScript(), "./asr/transcribe.py");
        String ffmpeg = asrProps == null ? "ffmpeg" : firstNonBlank(asrProps.getFfmpeg(), "ffmpeg");

        Path scriptPath = AsrEngineOptions.resolveScriptPath(script);
        if (scriptPath == null) {
            vo.setSuccess(false);
            vo.setMessage("转写脚本不存在：" + script);
            vo.setLatencyMs(System.currentTimeMillis() - start);
            return vo;
        }
        if ((python.contains("/") || python.contains("\\")) && !Files.isRegularFile(Path.of(python))) {
            vo.setSuccess(false);
            vo.setMessage("Python 解释器不存在：" + python);
            vo.setLatencyMs(System.currentTimeMillis() - start);
            return vo;
        }

        String ffmpegErr = runProbe(List.of(ffmpeg, "-version"), 5);
        if (ffmpegErr != null) {
            vo.setSuccess(false);
            vo.setMessage("ffmpeg 不可用：" + ffmpegErr);
            vo.setLatencyMs(System.currentTimeMillis() - start);
            return vo;
        }

        String whisperModule = script.contains("faster") ? "faster_whisper" : "mlx_whisper";
        String pyErr = runProbe(List.of(python, "-c", "import " + whisperModule), 15);
        if (pyErr != null) {
            vo.setSuccess(false);
            vo.setMessage("本地 Whisper 依赖未就绪（" + whisperModule + "）：" + pyErr);
            vo.setLatencyMs(System.currentTimeMillis() - start);
            return vo;
        }

        vo.setSuccess(true);
        vo.setMessage("本地环境就绪");
        vo.setDetail("python / ffmpeg / " + whisperModule + " 正常");
        vo.setLatencyMs(System.currentTimeMillis() - start);
        return vo;
    }

    String runProbe(List<String> cmd, int timeoutSeconds) {
        Path logFile = null;
        try {
            logFile = Files.createTempFile("asr-probe-", ".log");
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.environment().put("PYTHONIOENCODING", "utf-8");
            pb.redirectErrorStream(true);
            pb.redirectOutput(logFile.toFile());
            Process process = pb.start();
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
                return "检测超时（" + timeoutSeconds + "s）";
            }
            if (process.exitValue() != 0) {
                String msg = Files.readString(logFile, StandardCharsets.UTF_8).trim();
                return shorten(msg.isEmpty() ? "退出码 " + process.exitValue() : msg, 120);
            }
            return null;
        } catch (Exception e) {
            return shorten(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), 120);
        } finally {
            if (logFile != null) {
                try {
                    Files.deleteIfExists(logFile);
                } catch (IOException ignored) {
                    // 临时探测日志清理失败不影响主流程
                }
            }
        }
    }

    private Snapshot merge(AiLlmSettingsForm form, Snapshot base) {
        if (form == null) {
            throw new BizException("请填写 AI 设置");
        }
        String provider = normalizeProvider(form.getProvider(), base.provider());
        String localBaseUrl = normalizeUrl(
                firstNonBlank(form.getLocalBaseUrl(), base.localBaseUrl(), DEFAULT_LOCAL_URL), "http://");
        String localModel = firstNonBlank(form.getLocalModel(), base.localModel(), DEFAULT_LOCAL_MODEL);
        String cloudBaseUrl = normalizeUrl(
                firstNonBlank(form.getCloudBaseUrl(), base.cloudBaseUrl(), ""), "https://");
        String cloudModel = firstNonBlank(form.getCloudModel(), base.cloudModel(), "");

        String apiKey = base.cloudApiKey();
        if (form.getApiKey() != null && StringUtils.hasText(form.getApiKey())) {
            apiKey = form.getApiKey().trim();
        } else if (Boolean.TRUE.equals(form.getClearApiKey())) {
            apiKey = "";
        }
        boolean jsonMode = form.getJsonMode() == null ? base.jsonMode() : form.getJsonMode();
        String asrEngineType = StringUtils.hasText(form.getAsrEngineType())
                ? AsrEngineOptions.canonicalize(form.getAsrEngineType())
                : base.asrEngineType();
        return new Snapshot(provider, localBaseUrl, localModel, cloudBaseUrl, cloudModel,
                apiKey, jsonMode, asrEngineType, TIME_FMT.format(LocalDateTime.now()));
    }

    private void validate(Snapshot s) {
        if (!"ollama".equals(s.provider()) && !"cloud".equals(s.provider())) {
            throw new BizException("AI 模式只能是本地 Ollama 或云端 API");
        }
        if ("cloud".equals(s.provider())) {
            requireUrl(s.cloudBaseUrl(), "云端 API 地址");
            requireText(s.cloudModel(), "云端模型名");
            requireText(s.cloudApiKey(), "云端 API Key");
        } else {
            requireUrl(s.localBaseUrl(), "本地 Ollama 地址");
            requireText(s.localModel(), "本地模型名");
        }
        if (StringUtils.hasText(s.asrEngineType()) && !AsrEngineOptions.isSupported(s.asrEngineType())) {
            throw new BizException("不支持的语音识别引擎：" + s.asrEngineType());
        }
    }

    private void requireUrl(String value, String label) {
        requireText(value, label);
        String v = value.trim().toLowerCase();
        if (!v.startsWith("http://") && !v.startsWith("https://")) {
            throw new BizException(label + "必须以 http:// 或 https:// 开头");
        }
    }

    private void requireText(String value, String label) {
        if (!StringUtils.hasText(value)) {
            throw new BizException("请填写" + label);
        }
    }

    /** 用户经常只填 api.deepseek.com/v1，这里自动补协议，避免保存时才报错 */
    private String normalizeUrl(String url, String defaultScheme) {
        if (!StringUtils.hasText(url)) {
            return "";
        }
        String v = url.trim();
        return v.contains("://") ? v : defaultScheme + v;
    }

    private String normalizeProvider(String requested, String fallback) {
        String p = StringUtils.hasText(requested) ? requested.trim().toLowerCase() : fallback;
        return StringUtils.hasText(p) ? p : "ollama";
    }

    private void assertAdmin(Long operatorId) {
        if (operatorId == null) {
            throw new BizException(401, "请先登录");
        }
        SysUser user = userMapper.selectById(operatorId);
        if (user == null || (user.getStatus() != null && user.getStatus() == 0)) {
            throw new BizException(401, "操作人不存在或会话已失效");
        }
        if (!"ADMIN".equals(user.getRole())) {
            throw new BizException(403, "只有管理员可以修改 AI 引擎设置");
        }
    }

    private void load() throws IOException {
        Path file = settingsPath();
        if (!Files.exists(file)) {
            current = snapshotFromProperties();
            apply(current);
            log.info("AI 引擎配置使用启动参数：provider={}", current.provider());
            return;
        }
        Stored stored = objectMapper.readValue(file.toFile(), Stored.class);
        Snapshot s = fromStored(stored);
        validate(s);
        current = s;
        apply(s);
        log.info("已加载 AI 引擎配置：provider={}, model={}, file={}", s.provider(),
                "cloud".equals(s.provider()) ? s.cloudModel() : s.localModel(), file);
    }

    private void persist(Snapshot s) {
        Path file = settingsPath();
        Path tmp = null;
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            tmp = Files.createTempFile(parent, "llm-config-", ".tmp");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), toStored(s));
            restrictPermissions(tmp);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // 临时文件清理失败不影响主流程
                }
            }
            log.warn("保存 AI 引擎配置失败", e);
            throw new BizException("保存 AI 设置失败：" + e.getMessage());
        }
    }

    private void restrictPermissions(Path file) {
        try {
            Set<PosixFilePermission> perms = EnumSet.of(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(file, perms);
        } catch (Exception ignored) {
            // Windows 等不支持 POSIX 权限时退化为默认权限
        }
    }

    private Path settingsPath() {
        String value = StringUtils.hasText(settingsFile)
                ? settingsFile.trim()
                : System.getProperty("user.home") + "/.meeting-ai/llm-config.json";
        return Path.of(value).toAbsolutePath().normalize();
    }

    private Snapshot fromStored(Stored stored) {
        return new Snapshot(
                normalizeProvider(stored.getProvider(), "ollama"),
                firstNonBlank(stored.getLocalBaseUrl(), DEFAULT_LOCAL_URL),
                firstNonBlank(stored.getLocalModel(), DEFAULT_LOCAL_MODEL),
                firstNonBlank(stored.getCloudBaseUrl(), ""),
                firstNonBlank(stored.getCloudModel(), ""),
                firstNonBlank(stored.getCloudApiKey(), ""),
                stored.getJsonMode() == null || stored.getJsonMode(),
                AsrEngineOptions.canonicalize(
                        firstNonBlank(stored.getAsrEngineType(), defaultAsrEngine())),
                stored.getUpdatedAt());
    }

    private Stored toStored(Snapshot s) {
        Stored stored = new Stored();
        stored.setProvider(s.provider());
        stored.setLocalBaseUrl(s.localBaseUrl());
        stored.setLocalModel(s.localModel());
        stored.setCloudBaseUrl(s.cloudBaseUrl());
        stored.setCloudModel(s.cloudModel());
        stored.setCloudApiKey(s.cloudApiKey());
        stored.setJsonMode(s.jsonMode());
        stored.setAsrEngineType(s.asrEngineType());
        stored.setUpdatedAt(s.updatedAt());
        return stored;
    }

    private Snapshot snapshotFromProperties() {
        AiProperties.Llm llm = aiProperties.getLlm();
        String provider = normalizeProvider(llm.getProvider(), "ollama");
        boolean cloud = "cloud".equals(provider);
        String localBaseUrl = cloud ? DEFAULT_LOCAL_URL : firstNonBlank(llm.getBaseUrl(), DEFAULT_LOCAL_URL);
        String localModel = cloud ? DEFAULT_LOCAL_MODEL : firstNonBlank(llm.getModel(), DEFAULT_LOCAL_MODEL);
        return new Snapshot(provider, localBaseUrl, localModel,
                cloud ? firstNonBlank(llm.getBaseUrl(), "") : "",
                cloud ? firstNonBlank(llm.getModel(), "") : "",
                cloud ? firstNonBlank(llm.getApiKey(), "") : "",
                llm.isJsonMode(), defaultAsrEngine(), null);
    }

    private String defaultAsrEngine() {
        if (aiProperties.getAsr() != null && aiProperties.getAsr().isForceLocal()) {
            return AsrEngineOptions.fromWhisperLanguage(aiProperties.getAsr().getLanguage());
        }
        TencentFlashAsrClient client = tencentAsrProvider == null ? null : tencentAsrProvider.getIfAvailable();
        return client != null ? client.engineType() : "16k_zh";
    }

    private void apply(Snapshot s) {
        AiProperties.Llm llm = aiProperties.getLlm();
        boolean cloud = "cloud".equals(s.provider());
        llm.setProvider(s.provider());
        if (cloud) {
            llm.setBaseUrl(s.cloudBaseUrl());
            llm.setModel(s.cloudModel());
            llm.setApiKey(s.cloudApiKey());
        } else {
            llm.setBaseUrl(s.localBaseUrl());
            llm.setModel(s.localModel());
            llm.setApiKey("");
        }
        llm.setJsonMode(s.jsonMode());
        if (AsrEngineOptions.isLocalEngine(s.asrEngineType())) {
            aiProperties.getAsr().setForceLocal(true);
            aiProperties.getAsr().setLanguage(AsrEngineOptions.toWhisperLanguage(s.asrEngineType()));
        } else {
            aiProperties.getAsr().setForceLocal(false);
            TencentFlashAsrClient tencent = tencentAsrProvider == null ? null : tencentAsrProvider.getIfAvailable();
            if (tencent != null && StringUtils.hasText(s.asrEngineType())) {
                tencent.updateEngineType(s.asrEngineType());
            }
        }
        version.incrementAndGet();
    }

    private AiLlmSettingsVO toVO(Snapshot s) {
        AiLlmSettingsVO vo = new AiLlmSettingsVO();
        vo.setProvider(s.provider());
        vo.setLocalBaseUrl(s.localBaseUrl());
        vo.setLocalModel(s.localModel());
        vo.setCloudBaseUrl(s.cloudBaseUrl());
        vo.setCloudModel(s.cloudModel());
        vo.setJsonMode(s.jsonMode());
        vo.setApiKeyConfigured(StringUtils.hasText(s.cloudApiKey()));
        vo.setApiKeyMasked(mask(s.cloudApiKey()));
        vo.setAsrEngineType(s.asrEngineType());
        vo.setUpdatedAt(s.updatedAt());
        return vo;
    }

    private String mask(String key) {
        if (!StringUtils.hasText(key)) {
            return "";
        }
        String k = key.trim();
        if (k.length() <= 8) {
            return "****";
        }
        if (k.length() <= 12) {
            return k.substring(0, 2) + "****" + k.substring(k.length() - 2);
        }
        return k.substring(0, 3) + "****" + k.substring(k.length() - 4);
    }

    private String firstNonBlank(String a, String b) {
        return firstNonBlank(a, b, "");
    }

    private String firstNonBlank(String a, String b, String fallback) {
        if (StringUtils.hasText(a)) {
            return a.trim();
        }
        if (StringUtils.hasText(b)) {
            return b.trim();
        }
        return fallback;
    }

    private String shorten(String s, int max) {
        if (s == null) {
            return "";
        }
        String oneLine = s.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "…";
    }
}
