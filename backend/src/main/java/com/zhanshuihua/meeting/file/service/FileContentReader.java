package com.zhanshuihua.meeting.file.service;

import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

/**
 * 会议文件的磁盘访问与媒体探测。
 * 抽出来供 FileService 与 AiTaskRunner 共用，避免两者互相依赖。
 */
@Slf4j
@Component
public class FileContentReader {

    @Value("${meeting.upload-dir:./uploads}")
    private String uploadDir;

    public Path resolve(MeetingFile file) {
        Path dir = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path target = dir.resolve(file.getStoredName()).normalize();
        if (!target.startsWith(dir)) {
            throw new BizException("文件路径非法");
        }
        return target;
    }

    public String readText(MeetingFile file) {
        Path target = resolve(file);
        try {
            return Files.readString(target, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new BizException("读取文字稿失败，请重新上传");
        }
    }

    /** 用 ffprobe 读取音频时长；失败返回 null，不阻塞预检 */
    public Integer probeDurationSeconds(MeetingFile file) {
        Path target = resolve(file);
        if (!Files.exists(target)) {
            return null;
        }
        Process process = null;
        try {
            ProcessBuilder pb = new ProcessBuilder("ffprobe", "-v", "error",
                    "-show_entries", "format=duration",
                    "-of", "default=noprint_wrappers=1:nokey=1", target.toString());
            pb.redirectErrorStream(true);
            process = pb.start();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (output.isEmpty()) {
                return null;
            }
            double seconds = Double.parseDouble(output);
            return seconds <= 0 ? null : (int) Math.round(seconds);
        } catch (Exception e) {
            log.debug("ffprobe 读取时长失败 file={}：{}", file.getOriginalName(), e.getMessage());
            return null;
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }
}
