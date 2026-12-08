package com.zhanshuihua.meeting.ai.asr;

import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * 语音转写引擎与语种选项规范化工具。
 * 统一管理腾讯云 ASR（16k_zh / 16k_zh-PY / 16k_en / 16k_ca）与本地 Whisper（local_auto / local_zh / local_en / local_yue）。
 */
public final class AsrEngineOptions {

    public static final Set<String> LOCAL_ENGINES = Set.of(
            "local_auto", "local_zh", "local_en", "local_yue");

    private AsrEngineOptions() {
    }

    public static boolean isLocalEngine(String engine) {
        if (!StringUtils.hasText(engine)) {
            return false;
        }
        String key = engine.trim().toLowerCase(Locale.ROOT);
        return "local".equals(key) || LOCAL_ENGINES.contains(key);
    }

    public static boolean isCloudEngine(String engine) {
        return TencentFlashAsrClient.isSupportedEngine(engine);
    }

    public static boolean isSupported(String engine) {
        return isLocalEngine(engine) || isCloudEngine(engine);
    }

    public static String canonicalize(String engine) {
        if (!StringUtils.hasText(engine)) {
            return "16k_zh";
        }
        String key = engine.trim().toLowerCase(Locale.ROOT);
        if ("local".equals(key)) {
            return "local_auto";
        }
        if (LOCAL_ENGINES.contains(key)) {
            return key;
        }
        return TencentFlashAsrClient.canonicalizeEngine(engine);
    }

    public static String toWhisperLanguage(String localEngine) {
        String key = canonicalize(localEngine);
        return switch (key) {
            case "local_zh" -> "zh";
            case "local_en" -> "en";
            case "local_yue" -> "yue";
            default -> "auto";
        };
    }

    public static String fromWhisperLanguage(String language) {
        if (!StringUtils.hasText(language)) {
            return "local_auto";
        }
        return switch (language.trim().toLowerCase(Locale.ROOT)) {
            case "zh", "local_zh" -> "local_zh";
            case "en", "local_en" -> "local_en";
            case "yue", "local_yue" -> "local_yue";
            default -> "local_auto";
        };
    }

    public static Path resolveScriptPath(String script) {
        return resolveScriptPath(script, Path.of("").toAbsolutePath().normalize());
    }

    public static Path resolveScriptPath(String script, Path workingDir) {
        if (!StringUtils.hasText(script)) {
            return null;
        }
        String trimmed = script.trim();
        Path raw = Path.of(trimmed);
        if (raw.isAbsolute()) {
            Path normalized = raw.normalize();
            return Files.isRegularFile(normalized) ? normalized : null;
        }
        Path base = workingDir == null ? Path.of("").toAbsolutePath().normalize() : workingDir.toAbsolutePath().normalize();
        Path direct = base.resolve(trimmed).normalize();
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path backendRel = base.resolve("backend").resolve(trimmed).normalize();
        return Files.isRegularFile(backendRel) ? backendRel : null;
    }

    public static String localLanguageLabel(String engineOrLang) {
        if (!StringUtils.hasText(engineOrLang)) {
            return "";
        }
        return switch (engineOrLang.trim().toLowerCase(Locale.ROOT)) {
            case "local", "local_auto", "auto" -> "自动";
            case "local_zh", "zh" -> "普通话";
            case "local_en", "en" -> "英语";
            case "local_yue", "yue" -> "粤语";
            default -> "";
        };
    }

    public static String engineLabel(String engine) {
        String canonical = canonicalize(engine);
        if (isLocalEngine(canonical)) {
            String lang = localLanguageLabel(canonical);
            return lang.isEmpty() ? "本地 Whisper" : "本地 Whisper · " + lang;
        }
        return "腾讯云 ASR · " + TencentFlashAsrClient.engineLabel(canonical);
    }
}
