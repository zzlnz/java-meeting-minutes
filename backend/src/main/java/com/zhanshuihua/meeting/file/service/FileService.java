package com.zhanshuihua.meeting.file.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.dto.AiTaskVO;
import com.zhanshuihua.meeting.ai.service.AiTaskService;
import com.zhanshuihua.meeting.common.AuditService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.PageResult;
import com.zhanshuihua.meeting.file.dto.BatchPrecheckVO;
import com.zhanshuihua.meeting.file.dto.FileForm;
import com.zhanshuihua.meeting.file.dto.FileVO;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.mapper.MeetingMapper;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 会议文件全流程：批量上传、检索、标签、删除、解析。
 * meeting.audio_path/transcript 仍作为 AI 流水线的当前输入，上传/解析时同步。
 */
@Service
@RequiredArgsConstructor
public class FileService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final Set<String> EXT_WHITE_LIST = Set.of(
            "mp3", "m4a", "wav", "aac", "amr", "webm", "ogg", "mp4", "txt");
    private static final Set<String> RUNNING_STATUS = Set.of(
            "QUEUED", "PARSING", "TRANSCRIBING", "EXTRACTING");
    private static final long MAX_TEXT_SIZE = 2L * 1024 * 1024;
    private static final int MAX_TAGS = 5;
    private static final int MAX_TAG_LENGTH = 20;
    private static final int MAX_BATCH_FILES = 10;
    private static final long MAX_BATCH_SIZE = 1024L * 1024 * 1024;
    private static final int MAX_BATCH_AUDIO_SECONDS = 3 * 60 * 60;

    private final MeetingFileMapper fileMapper;
    private final MeetingMapper meetingMapper;
    private final MeetingService meetingService;
    private final AiTaskService aiTaskService;
    private final SysUserMapper userMapper;
    private final AuditService auditService;
    private final FileContentReader contentReader;

    @Value("${meeting.upload-dir:./uploads}")
    private String uploadDir;

    public PageResult<FileVO> page(long page, long size, Long meetingId,
                                   String category, String tag, String keyword) {
        if (meetingId == null) {
            throw new BizException("请指定会议");
        }
        var qw = Wrappers.<MeetingFile>lambdaQuery().eq(MeetingFile::getMeetingId, meetingId);
        if (StringUtils.hasText(category)) {
            qw.eq(MeetingFile::getCategory, category.trim().toUpperCase());
        }
        if (StringUtils.hasText(tag)) {
            qw.like(MeetingFile::getTags, tag.trim());
        }
        if (StringUtils.hasText(keyword)) {
            qw.like(MeetingFile::getOriginalName, keyword.trim());
        }
        qw.orderByDesc(MeetingFile::getId);
        Page<MeetingFile> p = fileMapper.selectPage(new Page<>(page, size), qw);
        return PageResult.of(p.getTotal(), p.getCurrent(), p.getSize(), toVOList(p.getRecords()));
    }

    @Transactional(rollbackFor = Exception.class)
    public List<Long> upload(Long meetingId, MultipartFile[] files, Long uploadedBy) {
        Meeting m = meetingService.getMeeting(meetingId);
        checkPermission(m, uploadedBy, null);
        if (files == null || files.length == 0) {
            throw new BizException("请选择文件");
        }
        List<Long> ids = new ArrayList<>();
        for (MultipartFile file : files) {
            ids.add(saveOne(m, file, uploadedBy));
        }
        auditService.record(uploadedBy, "FILE", "UPLOAD", meetingId, "上传 " + ids.size() + " 个文件");
        return ids;
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, FileForm form, Long operatorId) {
        MeetingFile f = get(id);
        Meeting m = meetingService.getMeeting(f.getMeetingId());
        checkPermission(m, operatorId, f.getUploadedBy());
        if (form != null && StringUtils.hasText(form.getCategory())) {
            String category = form.getCategory().trim().toUpperCase();
            if (!Set.of("AUDIO", "TEXT").contains(category)) {
                throw new BizException("文件分类只能是 AUDIO 或 TEXT");
            }
            f.setCategory(category);
        }
        if (form != null) {
            f.setTags(normalizeTags(form.getTags()));
        }
        fileMapper.updateById(f);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, Long operatorId) {
        deleteOne(id, operatorId);
    }

    @Transactional(rollbackFor = Exception.class)
    public int batchDelete(List<Long> ids, Long operatorId) {
        if (ids == null || ids.isEmpty()) {
            throw new BizException("请选择要删除的文件");
        }
        int count = 0;
        for (Long id : ids) {
            deleteOne(id, operatorId);
            count++;
        }
        return count;
    }

    /** 用指定文件作为输入创建 AI 解析任务；同一会议串行复用 ai_task 的防重复校验 */
    @Transactional(rollbackFor = Exception.class)
    public AiTaskVO parse(Long id, Long operatorId) {
        MeetingFile f = get(id);
        Meeting m = meetingService.getMeeting(f.getMeetingId());
        checkPermission(m, operatorId, f.getUploadedBy());
        if (isRunning(f.getParseStatus())) {
            throw new BizException(409, "该文件正在解析中");
        }
        if ("AUDIO".equals(f.getCategory())) {
            m.setAudioPath(f.getFilePath());
            m.setAudioName(f.getOriginalName());
            m.setAudioSize(f.getFileSize());
            meetingMapper.updateById(m);
        } else {
            String text = StringUtils.hasText(f.getContent()) ? f.getContent() : contentReader.readText(f);
            m.setTranscript(text);
            m.setTranscriptSource("MANUAL");
            meetingMapper.updateById(m);
            f.setContent(text);
            f.setContentSource("MANUAL");
        }
        AiTaskVO task = aiTaskService.create(m.getId());
        f.setParseStatus("QUEUED");
        f.setTaskNo(task.getTaskNo());
        f.setErrorMsg(null);
        fileMapper.updateById(f);
        auditService.record(operatorId, "FILE", "PARSE", id, "开始解析：" + f.getOriginalName());
        return task;
    }

    /**
     * 批量生成前的预检：只读，不创建任务。
     * 返回可用文件、不可用原因、大小/时长/预计耗时和限制提示。
     */
    public BatchPrecheckVO batchPrecheck(Long meetingId, List<Long> fileIds, Long operatorId) {
        Meeting m = meetingService.getMeeting(meetingId);
        checkPermission(m, operatorId, null);

        List<MeetingFile> files = resolveBatchFiles(meetingId, fileIds);
        BatchPrecheckVO vo = new BatchPrecheckVO();
        vo.setMeetingId(meetingId);
        vo.setTotalSelected(files.size());
        if (fileIds != null && !fileIds.isEmpty()
                && files.size() < (int) fileIds.stream().filter(Objects::nonNull).distinct().count()) {
            vo.getWarnings().add("部分文件不存在或不属于该会议，已自动忽略");
        }
        if (files.isEmpty()) {
            vo.setCanStart(false);
            vo.setBlockReason("没有可用的文件");
            return vo;
        }

        boolean running = aiTaskService.hasRunningTask(meetingId);
        vo.setRunning(running);
        if (running) {
            vo.setCanStart(false);
            vo.setBlockReason("当前会议已有生成任务在运行，请等待完成");
        }

        int audioSeconds = 0;
        int textChars = 0;
        long totalSize = 0;
        boolean durationEstimated = false;
        for (MeetingFile f : files) {
            totalSize += f.getFileSize() == null ? 0 : f.getFileSize();
            if (isRunning(f.getParseStatus())) {
                unavailable(vo, f, "该文件正在解析中");
                continue;
            }
            if ("TEXT".equals(f.getCategory())) {
                String content;
                try {
                    content = contentReader.readText(f);
                } catch (BizException e) {
                    unavailable(vo, f, e.getMessage());
                    continue;
                }
                if (!StringUtils.hasText(content)) {
                    unavailable(vo, f, "文字稿内容为空");
                    continue;
                }
                textChars += content.length();
                vo.getEligibleFiles().add(batchFile(f, null));
            } else if ("AUDIO".equals(f.getCategory())) {
                Path path = contentReader.resolve(f);
                if (!Files.exists(path)) {
                    unavailable(vo, f, "磁盘文件缺失");
                    continue;
                }
                Integer duration = contentReader.probeDurationSeconds(f);
                if (duration == null) {
                    duration = estimateAudioSeconds(f.getFileSize());
                    durationEstimated = true;
                }
                audioSeconds += duration;
                vo.getEligibleFiles().add(batchFile(f, duration));
            } else {
                unavailable(vo, f, "暂不支持该文件类型");
            }
        }

        vo.setEligibleCount(vo.getEligibleFiles().size());
        vo.setUnavailableCount(vo.getUnavailableFiles().size());
        vo.setTotalSize(totalSize);
        vo.setTotalSizeText(sizeText(totalSize));
        vo.setAudioDurationSeconds(audioSeconds);
        vo.setAudioDurationText(durationText(audioSeconds));
        vo.setDurationEstimated(durationEstimated);

        if (vo.isCanStart() == false && vo.getBlockReason() == null && vo.getEligibleCount() == 0) {
            vo.setBlockReason("没有可用的文件");
        }
        if (files.size() > MAX_BATCH_FILES) {
            vo.setCanStart(false);
            vo.setBlockReason("一次最多选择 " + MAX_BATCH_FILES + " 个文件");
        }
        if (audioSeconds > MAX_BATCH_AUDIO_SECONDS) {
            vo.setCanStart(false);
            vo.setBlockReason("音频总时长超过 3 小时，请分批生成");
        }
        if (totalSize > MAX_BATCH_SIZE) {
            vo.setCanStart(false);
            vo.setBlockReason("文件总大小超过 1GB，请分批生成");
        }
        if ("CANCELLED".equals(m.getStatus())) {
            vo.setCanStart(false);
            vo.setBlockReason("会议已取消，不能生成纪要");
        }
        if ("PUBLISHED".equals(m.getStatus())) {
            vo.getWarnings().add("当前纪要已发布，批量生成会创建一个新的草稿版本");
        }
        if ("DRAFT".equals(m.getStatus()) || "ONGOING".equals(m.getStatus())) {
            vo.getWarnings().add("会议尚未结束，生成结果不会进入待确认；建议结束会议后再生成");
        }
        if (durationEstimated) {
            vo.getWarnings().add("部分音频无法读取精确时长，预计耗时按文件大小估算");
        }

        long estimatedChars = textChars + (long) audioSeconds * 3;
        int asr = (int) Math.ceil(audioSeconds * 0.35);
        int llm = (int) Math.ceil(estimatedChars / 1200.0) * 4;
        int total = Math.max(20, asr + llm + vo.getEligibleCount() * 5 + 10);
        vo.setEstimatedMinSeconds((int) Math.round(total * 0.7));
        vo.setEstimatedMaxSeconds((int) Math.round(total * 1.5));
        int minMinutes = Math.max(1, (int) Math.ceil(vo.getEstimatedMinSeconds() / 60.0));
        int maxMinutes = Math.max(minMinutes, (int) Math.ceil(vo.getEstimatedMaxSeconds() / 60.0));
        vo.setEstimatedText(minMinutes == maxMinutes
                ? "约 " + minMinutes + " 分钟"
                : "约 " + minMinutes + "–" + maxMinutes + " 分钟");
        if (vo.getEligibleCount() > 0 && vo.getBlockReason() == null) {
            vo.setCanStart(true);
        }
        return vo;
    }

    /** 创建一个批次任务：同一场会议、多个文件、最终生成一份统一纪要 */
    @Transactional(rollbackFor = Exception.class)
    public AiTaskVO batchParse(Long meetingId, List<Long> fileIds, Long operatorId) {
        Meeting m = meetingService.getMeeting(meetingId);
        checkPermission(m, operatorId, null);
        if (fileIds == null || fileIds.isEmpty()) {
            throw new BizException("请选择要生成纪要的文件");
        }
        if (fileIds.size() > MAX_BATCH_FILES) {
            throw new BizException("一次最多选择 " + MAX_BATCH_FILES + " 个文件");
        }
        List<MeetingFile> files = resolveBatchFiles(meetingId, fileIds);
        if (files.size() != (int) fileIds.stream().filter(Objects::nonNull).distinct().count()) {
            throw new BizException("部分文件不存在或不属于该会议");
        }
        if ("CANCELLED".equals(m.getStatus())) {
            throw new BizException(409, "会议已取消，不能生成纪要");
        }
        if (aiTaskService.hasRunningTask(meetingId)) {
            throw new BizException(409, "当前会议已有生成任务在运行");
        }
        long totalSize = files.stream().mapToLong(f -> f.getFileSize() == null ? 0 : f.getFileSize()).sum();
        if (totalSize > MAX_BATCH_SIZE) {
            throw new BizException("文件总大小超过 1GB，请分批生成");
        }
        int audioSeconds = 0;
        for (MeetingFile f : files) {
            if (isRunning(f.getParseStatus())) {
                throw new BizException(409, "文件正在解析中：" + f.getOriginalName());
            }
            if ("TEXT".equals(f.getCategory())) {
                String content = StringUtils.hasText(f.getContent())
                        ? f.getContent() : contentReader.readText(f);
                if (!StringUtils.hasText(content)) {
                    throw new BizException("文字稿内容为空：" + f.getOriginalName());
                }
            } else if ("AUDIO".equals(f.getCategory())) {
                if (!Files.exists(contentReader.resolve(f))) {
                    throw new BizException("音频文件不存在：" + f.getOriginalName());
                }
                Integer duration = contentReader.probeDurationSeconds(f);
                audioSeconds += duration == null ? estimateAudioSeconds(f.getFileSize()) : duration;
            } else {
                throw new BizException("暂不支持该文件类型：" + f.getOriginalName());
            }
        }
        if (audioSeconds > MAX_BATCH_AUDIO_SECONDS) {
            throw new BizException("音频总时长超过 3 小时，请分批生成");
        }
        AiTaskVO task = aiTaskService.createBatch(meetingId, files);
        for (MeetingFile f : files) {
            f.setParseStatus("QUEUED");
            f.setTaskNo(task.getTaskNo());
            f.setErrorMsg(null);
            fileMapper.updateById(f);
        }
        auditService.record(operatorId, "FILE", "BATCH_PARSE", meetingId,
                "批量生成纪要：" + files.size() + " 个文件");
        return task;
    }

    /** 音频在线播放：返回磁盘文件路径，非音频或文件不存在时报错 */
    public Path previewPath(Long id) {
        MeetingFile f = get(id);
        if (!"AUDIO".equals(f.getCategory())) {
            throw new BizException("只有录音文件支持在线播放");
        }
        Path target = contentReader.resolve(f);
        if (!Files.exists(target)) {
            throw new BizException(404, "文件不存在或已被删除");
        }
        return target;
    }

    /** 文字稿预览：优先返回该文件自己的内容，兼容旧的会议级转写 */
    public Map<String, Object> text(Long id) {
        MeetingFile f = get(id);
        String content;
        if ("TEXT".equals(f.getCategory())) {
            content = StringUtils.hasText(f.getContent()) ? f.getContent() : contentReader.readText(f);
        } else if (StringUtils.hasText(f.getContent())) {
            content = f.getContent();
        } else {
            content = meetingService.getMeeting(f.getMeetingId()).getTranscript();
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", f.getId());
        data.put("fileName", f.getOriginalName());
        data.put("category", f.getCategory());
        data.put("contentSource", f.getContentSource());
        data.put("content", content == null ? "" : content);
        if (StringUtils.hasText(f.getTranscriptSegments())) {
            try {
                data.put("segments", JSON.readValue(f.getTranscriptSegments(), List.class));
            } catch (Exception ignored) {
                // 历史脏数据不影响文本预览
            }
        }
        return data;
    }

    private Long saveOne(Meeting m, MultipartFile file, Long uploadedBy) {
        if (file == null || file.isEmpty()) {
            throw new BizException("文件为空");
        }
        String original = StringUtils.hasText(file.getOriginalFilename())
                ? file.getOriginalFilename() : "unknown";
        String ext = extensionOf(original);
        if (!EXT_WHITE_LIST.contains(ext)) {
            throw new BizException("只支持 mp3 / m4a / wav / aac / amr / txt");
        }
        boolean audio = !"txt".equals(ext);
        if (!audio && file.getSize() > MAX_TEXT_SIZE) {
            throw new BizException("文字稿不能超过 2MB，请拆分后上传");
        }

        String storedName = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path dir = Paths.get(uploadDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(dir);
            Path target = dir.resolve(storedName).normalize();
            if (!target.startsWith(dir)) {
                throw new BizException("非法文件名");
            }
            file.transferTo(target);
        } catch (IOException e) {
            throw new BizException("文件保存失败: " + e.getMessage());
        }

        MeetingFile f = new MeetingFile();
        f.setMeetingId(m.getId());
        f.setOriginalName(original);
        f.setStoredName(storedName);
        f.setFilePath("uploads/" + storedName);
        f.setFileSize(file.getSize());
        f.setFileExt(ext);
        f.setCategory(audio ? "AUDIO" : "TEXT");
        f.setTags(audio ? "录音" : "文字稿");
        f.setParseStatus("UPLOADED");
        f.setUploadedBy(uploadedBy);
        if (!audio) {
            try {
                f.setContent(new String(file.getBytes(), StandardCharsets.UTF_8));
                f.setContentSource("MANUAL");
            } catch (IOException e) {
                throw new BizException("文字稿读取失败");
            }
        }
        fileMapper.insert(f);

        // 同步会议当前输入，保持既有“AI 生成纪要”入口可用
        if (audio) {
            m.setAudioPath(f.getFilePath());
            m.setAudioName(original);
            m.setAudioSize(file.getSize());
        } else {
            m.setTranscript(f.getContent());
            m.setTranscriptSource("MANUAL");
        }
        meetingMapper.updateById(m);
        return f.getId();
    }

    private List<MeetingFile> resolveBatchFiles(Long meetingId, List<Long> fileIds) {
        var qw = Wrappers.<MeetingFile>lambdaQuery().eq(MeetingFile::getMeetingId, meetingId);
        if (fileIds != null && !fileIds.isEmpty()) {
            List<Long> ids = fileIds.stream().filter(Objects::nonNull).distinct().toList();
            if (ids.isEmpty()) {
                return List.of();
            }
            qw.in(MeetingFile::getId, ids);
        }
        qw.orderByAsc(MeetingFile::getId);
        return fileMapper.selectList(qw);
    }

    private boolean isRunning(String parseStatus) {
        return parseStatus != null && RUNNING_STATUS.contains(parseStatus);
    }

    private void unavailable(BatchPrecheckVO vo, MeetingFile f, String reason) {
        BatchPrecheckVO.UnavailableFile item = new BatchPrecheckVO.UnavailableFile();
        item.setId(f.getId());
        item.setOriginalName(f.getOriginalName());
        item.setReason(reason);
        vo.getUnavailableFiles().add(item);
    }

    private BatchPrecheckVO.BatchFileVO batchFile(MeetingFile f, Integer duration) {
        BatchPrecheckVO.BatchFileVO item = new BatchPrecheckVO.BatchFileVO();
        item.setId(f.getId());
        item.setOriginalName(f.getOriginalName());
        item.setCategory(f.getCategory());
        item.setFileSize(f.getFileSize());
        item.setFileSizeText(sizeText(f.getFileSize()));
        item.setDurationSeconds(duration);
        item.setDurationText(duration == null ? "—" : durationText(duration));
        item.setStatus(f.getParseStatus());
        return item;
    }

    private int estimateAudioSeconds(Long size) {
        if (size == null || size <= 0) {
            return 0;
        }
        // 按 128kbps 估算：1 秒约 16KB
        return (int) Math.max(1, size / 16000);
    }

    private String durationText(int seconds) {
        if (seconds <= 0) {
            return "—";
        }
        int minutes = seconds / 60;
        int rest = seconds % 60;
        if (minutes == 0) {
            return rest + " 秒";
        }
        return minutes + " 分" + (rest > 0 ? " " + rest + " 秒" : "");
    }

    private void deleteOne(Long id, Long operatorId) {
        MeetingFile f = get(id);
        Meeting m = meetingService.getMeeting(f.getMeetingId());
        checkPermission(m, operatorId, f.getUploadedBy());
        deleteDisk(f);
        fileMapper.deleteById(id);

        if ("AUDIO".equals(f.getCategory()) && Objects.equals(m.getAudioPath(), f.getFilePath())) {
            MeetingFile latest = fileMapper.selectOne(Wrappers.<MeetingFile>lambdaQuery()
                    .eq(MeetingFile::getMeetingId, m.getId())
                    .eq(MeetingFile::getCategory, "AUDIO")
                    .orderByDesc(MeetingFile::getId)
                    .last("LIMIT 1"));
            m.setAudioPath(latest == null ? null : latest.getFilePath());
            m.setAudioName(latest == null ? null : latest.getOriginalName());
            m.setAudioSize(latest == null ? null : latest.getFileSize());
            meetingMapper.updateById(m);
        }
        auditService.record(operatorId, "FILE", "DELETE", id, "删除文件：" + f.getOriginalName());
    }

    private void deleteDisk(MeetingFile f) {
        try {
            Path dir = Paths.get(uploadDir).toAbsolutePath().normalize();
            Path target = dir.resolve(f.getStoredName()).normalize();
            if (target.startsWith(dir)) {
                Files.deleteIfExists(target);
            }
        } catch (IOException e) {
            // 磁盘删除失败不回滚数据库记录，避免文件列表永远删不掉
        }
    }

    private MeetingFile get(Long id) {
        MeetingFile f = fileMapper.selectById(id);
        if (f == null) {
            throw new BizException(404, "文件不存在");
        }
        return f;
    }

    private void checkPermission(Meeting meeting, Long operatorId, Long uploadedBy) {
        SysUser op = operatorId == null ? null : userMapper.selectById(operatorId);
        if (op == null) {
            throw new BizException(401, "操作人不存在");
        }
        boolean admin = "ADMIN".equals(op.getRole());
        boolean organizer = Objects.equals(meeting.getOrganizerId(), operatorId);
        boolean uploader = uploadedBy != null && Objects.equals(uploadedBy, operatorId);
        if (!admin && !organizer && !uploader) {
            throw new BizException(403, "只有管理员、会议组织者或上传人可以管理文件");
        }
    }

    private String normalizeTags(List<String> tags) {
        if (tags == null) {
            return null;
        }
        Set<String> cleaned = new LinkedHashSet<>();
        for (String tag : tags) {
            if (!StringUtils.hasText(tag)) {
                continue;
            }
            String value = tag.trim();
            if (value.length() > MAX_TAG_LENGTH) {
                value = value.substring(0, MAX_TAG_LENGTH);
            }
            cleaned.add(value);
            if (cleaned.size() >= MAX_TAGS) {
                break;
            }
        }
        return cleaned.isEmpty() ? null : String.join(",", cleaned);
    }

    private List<FileVO> toVOList(List<MeetingFile> files) {
        if (files.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> userIds = files.stream().map(MeetingFile::getUploadedBy)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> names = userIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(SysUser::getId, SysUser::getName, (a, b) -> a));

        List<FileVO> result = new ArrayList<>();
        for (MeetingFile f : files) {
            FileVO vo = new FileVO();
            vo.setId(f.getId());
            vo.setMeetingId(f.getMeetingId());
            vo.setOriginalName(f.getOriginalName());
            vo.setFileSize(f.getFileSize());
            vo.setFileSizeText(sizeText(f.getFileSize()));
            vo.setFileExt(f.getFileExt());
            vo.setCategory(f.getCategory());
            vo.setTags(StringUtils.hasText(f.getTags())
                    ? Arrays.stream(f.getTags().split(",")).filter(StringUtils::hasText).toList()
                    : List.of());
            vo.setParseStatus(f.getParseStatus());
            vo.setTaskNo(f.getTaskNo());
            vo.setErrorMsg(f.getErrorMsg());
            vo.setUploadedBy(f.getUploadedBy());
            vo.setUploadedByName(f.getUploadedBy() == null ? null : names.get(f.getUploadedBy()));
            vo.setCreatedAt(f.getCreatedAt());
            result.add(vo);
        }
        return result;
    }

    private String sizeText(Long size) {
        if (size == null) {
            return "—";
        }
        if (size < 1024) {
            return size + " B";
        }
        if (size < 1024 * 1024) {
            return String.format("%.1f KB", size / 1024.0);
        }
        return String.format("%.1f MB", size / 1024.0 / 1024.0);
    }

    private String extensionOf(String name) {
        int idx = name.lastIndexOf('.');
        return idx < 0 ? "" : name.substring(idx + 1).toLowerCase();
    }
}
