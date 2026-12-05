package com.zhanshuihua.meeting.file.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
            "mp3", "m4a", "wav", "aac", "amr", "webm", "ogg", "mp4", "txt", "md");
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
        LambdaQueryWrapper<MeetingFile> queryWrapper = Wrappers.<MeetingFile>lambdaQuery().eq(MeetingFile::getMeetingId, meetingId);
        if (StringUtils.hasText(category)) {
            queryWrapper.eq(MeetingFile::getCategory, category.trim().toUpperCase());
        }
        if (StringUtils.hasText(tag)) {
            queryWrapper.like(MeetingFile::getTags, tag.trim());
        }
        if (StringUtils.hasText(keyword)) {
            queryWrapper.like(MeetingFile::getOriginalName, keyword.trim());
        }
        queryWrapper.orderByDesc(MeetingFile::getId);
        long safePage = Math.max(page, 1);
        long safeSize = Math.min(Math.max(size, 1), 100);
        Page<MeetingFile> pageResult = fileMapper.selectPage(new Page<>(safePage, safeSize), queryWrapper);
        return PageResult.of(pageResult.getTotal(), pageResult.getCurrent(),
                pageResult.getSize(), toVOList(pageResult.getRecords()));
    }

    @Transactional(rollbackFor = Exception.class)
    public List<Long> upload(Long meetingId, MultipartFile[] files, Long uploadedBy) {
        Meeting meeting = meetingService.getMeeting(meetingId);
        checkPermission(meeting, uploadedBy, null);
        if (files == null || files.length == 0) {
            throw new BizException("请选择文件");
        }
        List<Long> ids = new ArrayList<>();
        for (MultipartFile file : files) {
            ids.add(saveOne(meeting, file, uploadedBy));
        }
        auditService.record(uploadedBy, "FILE", "UPLOAD", meetingId, "上传 " + ids.size() + " 个文件");
        return ids;
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, FileForm form, Long operatorId) {
        MeetingFile file = get(id);
        Meeting meeting = meetingService.getMeeting(file.getMeetingId());
        checkPermission(meeting, operatorId, file.getUploadedBy());
        if (form != null && StringUtils.hasText(form.getCategory())) {
            String category = form.getCategory().trim().toUpperCase();
            if (!Set.of("AUDIO", "TEXT").contains(category)) {
                throw new BizException("文件分类只能是 AUDIO 或 TEXT");
            }
            file.setCategory(category);
        }
        if (form != null) {
            file.setTags(normalizeTags(form.getTags()));
        }
        fileMapper.updateById(file);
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
        MeetingFile file = get(id);
        Meeting meeting = meetingService.getMeeting(file.getMeetingId());
        checkPermission(meeting, operatorId, file.getUploadedBy());
        if (isRunning(file.getParseStatus())) {
            throw new BizException(409, "该文件正在解析中");
        }
        if ("AUDIO".equals(file.getCategory())) {
            meeting.setAudioPath(file.getFilePath());
            meeting.setAudioName(file.getOriginalName());
            meeting.setAudioSize(file.getFileSize());
            meetingMapper.updateById(meeting);
        } else {
            String text = StringUtils.hasText(file.getContent()) ? file.getContent() : contentReader.readText(file);
            meeting.setTranscript(text);
            meeting.setTranscriptSource("MANUAL");
            meetingMapper.updateById(meeting);
            file.setContent(text);
            file.setContentSource("MANUAL");
        }
        AiTaskVO task = aiTaskService.create(meeting.getId(), operatorId);
        file.setParseStatus("QUEUED");
        file.setTaskNo(task.getTaskNo());
        file.setErrorMsg(null);
        fileMapper.updateById(file);
        auditService.record(operatorId, "FILE", "PARSE", id, "开始解析：" + file.getOriginalName());
        return task;
    }

    /**
     * 批量生成前的预检：只读，不创建任务。
     * 返回可用文件、不可用原因、大小/时长/预计耗时和限制提示。
     */
    public BatchPrecheckVO batchPrecheck(Long meetingId, List<Long> fileIds, Long operatorId) {
        Meeting meeting = meetingService.getMeeting(meetingId);
        checkPermission(meeting, operatorId, null);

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
        for (MeetingFile file : files) {
            totalSize += file.getFileSize() == null ? 0 : file.getFileSize();
            if (isRunning(file.getParseStatus())) {
                unavailable(vo, file, "该文件正在解析中");
                continue;
            }
            if ("TEXT".equals(file.getCategory())) {
                String content;
                try {
                    content = contentReader.readText(file);
                } catch (BizException e) {
                    unavailable(vo, file, e.getMessage());
                    continue;
                }
                if (!StringUtils.hasText(content)) {
                    unavailable(vo, file, "文字稿内容为空");
                    continue;
                }
                textChars += content.length();
                vo.getEligibleFiles().add(batchFile(file, null));
            } else if ("AUDIO".equals(file.getCategory())) {
                Path path = contentReader.resolve(file);
                if (!Files.exists(path)) {
                    unavailable(vo, file, "磁盘文件缺失");
                    continue;
                }
                Integer duration = contentReader.probeDurationSeconds(file);
                if (duration == null) {
                    duration = estimateAudioSeconds(file.getFileSize());
                    durationEstimated = true;
                }
                audioSeconds += duration;
                vo.getEligibleFiles().add(batchFile(file, duration));
            } else {
                unavailable(vo, file, "暂不支持该文件类型");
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
        if ("CANCELLED".equals(meeting.getStatus())) {
            vo.setCanStart(false);
            vo.setBlockReason("会议已取消，不能生成纪要");
        }
        if ("PUBLISHED".equals(meeting.getStatus())) {
            vo.getWarnings().add("当前纪要已发布，批量生成会创建一个新的草稿版本");
        }
        if ("DRAFT".equals(meeting.getStatus()) || "ONGOING".equals(meeting.getStatus())) {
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
        Meeting meeting = meetingService.getMeeting(meetingId);
        checkPermission(meeting, operatorId, null);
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
        if ("CANCELLED".equals(meeting.getStatus())) {
            throw new BizException(409, "会议已取消，不能生成纪要");
        }
        if (aiTaskService.hasRunningTask(meetingId)) {
            throw new BizException(409, "当前会议已有生成任务在运行");
        }
        long totalSize = files.stream().mapToLong(file -> file.getFileSize() == null ? 0 : file.getFileSize()).sum();
        if (totalSize > MAX_BATCH_SIZE) {
            throw new BizException("文件总大小超过 1GB，请分批生成");
        }
        int audioSeconds = 0;
        for (MeetingFile file : files) {
            if (isRunning(file.getParseStatus())) {
                throw new BizException(409, "文件正在解析中：" + file.getOriginalName());
            }
            if ("TEXT".equals(file.getCategory())) {
                String content = StringUtils.hasText(file.getContent())
                        ? file.getContent() : contentReader.readText(file);
                if (!StringUtils.hasText(content)) {
                    throw new BizException("文字稿内容为空：" + file.getOriginalName());
                }
            } else if ("AUDIO".equals(file.getCategory())) {
                if (!Files.exists(contentReader.resolve(file))) {
                    throw new BizException("音频文件不存在：" + file.getOriginalName());
                }
                Integer duration = contentReader.probeDurationSeconds(file);
                audioSeconds += duration == null ? estimateAudioSeconds(file.getFileSize()) : duration;
            } else {
                throw new BizException("暂不支持该文件类型：" + file.getOriginalName());
            }
        }
        if (audioSeconds > MAX_BATCH_AUDIO_SECONDS) {
            throw new BizException("音频总时长超过 3 小时，请分批生成");
        }
        AiTaskVO task = aiTaskService.createBatch(meetingId, files);
        for (MeetingFile file : files) {
            file.setParseStatus("QUEUED");
            file.setTaskNo(task.getTaskNo());
            file.setErrorMsg(null);
            fileMapper.updateById(file);
        }
        auditService.record(operatorId, "FILE", "BATCH_PARSE", meetingId,
                "批量生成纪要：" + files.size() + " 个文件");
        return task;
    }

    /** 音频在线播放：返回磁盘文件路径，非音频或文件不存在时报错 */
    public Path previewPath(Long id) {
        MeetingFile file = get(id);
        if (!"AUDIO".equals(file.getCategory())) {
            throw new BizException("只有录音文件支持在线播放");
        }
        Path target = contentReader.resolve(file);
        if (!Files.exists(target)) {
            throw new BizException(404, "文件不存在或已被删除");
        }
        return target;
    }

    /** 文字稿预览：优先返回该文件自己的内容，兼容旧的会议级转写 */
    public Map<String, Object> text(Long id) {
        MeetingFile file = get(id);
        String content;
        if ("TEXT".equals(file.getCategory())) {
            content = StringUtils.hasText(file.getContent()) ? file.getContent() : contentReader.readText(file);
        } else if (StringUtils.hasText(file.getContent())) {
            content = file.getContent();
        } else {
            content = meetingService.getMeeting(file.getMeetingId()).getTranscript();
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", file.getId());
        data.put("fileName", file.getOriginalName());
        data.put("category", file.getCategory());
        data.put("contentSource", file.getContentSource());
        data.put("content", content == null ? "" : content);
        if (StringUtils.hasText(file.getTranscriptSegments())) {
            try {
                data.put("segments", JSON.readValue(file.getTranscriptSegments(), List.class));
            } catch (Exception ignored) {
                // 历史脏数据不影响文本预览
            }
        }
        return data;
    }

    private Long saveOne(Meeting meeting, MultipartFile uploadFile, Long uploadedBy) {
        if (uploadFile == null || uploadFile.isEmpty()) {
            throw new BizException("文件为空");
        }
        String original = StringUtils.hasText(uploadFile.getOriginalFilename())
                ? uploadFile.getOriginalFilename() : "unknown";
        String ext = extensionOf(original);
        if (!EXT_WHITE_LIST.contains(ext)) {
            throw new BizException("只支持 mp3 / m4a / wav / aac / amr / txt / md");
        }
        boolean audio = !"txt".equals(ext) && !"md".equals(ext);
        if (!audio && uploadFile.getSize() > MAX_TEXT_SIZE) {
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
            uploadFile.transferTo(target);
        } catch (IOException e) {
            throw new BizException("文件保存失败: " + e.getMessage());
        }

        MeetingFile file = new MeetingFile();
        file.setMeetingId(meeting.getId());
        file.setOriginalName(original);
        file.setStoredName(storedName);
        file.setFilePath("uploads/" + storedName);
        file.setFileSize(uploadFile.getSize());
        file.setFileExt(ext);
        file.setCategory(audio ? "AUDIO" : "TEXT");
        file.setTags(audio ? "录音" : "文字稿");
        file.setParseStatus("UPLOADED");
        file.setUploadedBy(uploadedBy);
        if (!audio) {
            try {
                file.setContent(new String(uploadFile.getBytes(), StandardCharsets.UTF_8));
                file.setContentSource("MANUAL");
            } catch (IOException e) {
                throw new BizException("文字稿读取失败");
            }
        }
        fileMapper.insert(file);

        // 同步会议当前输入，保持既有“AI 生成纪要”入口可用
        if (audio) {
            meeting.setAudioPath(file.getFilePath());
            meeting.setAudioName(original);
            meeting.setAudioSize(file.getFileSize());
        } else {
            meeting.setTranscript(file.getContent());
            meeting.setTranscriptSource("MANUAL");
        }
        meetingMapper.updateById(meeting);
        return file.getId();
    }

    private List<MeetingFile> resolveBatchFiles(Long meetingId, List<Long> fileIds) {
        LambdaQueryWrapper<MeetingFile> queryWrapper = Wrappers.<MeetingFile>lambdaQuery().eq(MeetingFile::getMeetingId, meetingId);
        if (fileIds != null && !fileIds.isEmpty()) {
            List<Long> ids = fileIds.stream().filter(Objects::nonNull).distinct().toList();
            if (ids.isEmpty()) {
                return List.of();
            }
            queryWrapper.in(MeetingFile::getId, ids);
        }
        queryWrapper.orderByAsc(MeetingFile::getId);
        return fileMapper.selectList(queryWrapper);
    }

    private boolean isRunning(String parseStatus) {
        return parseStatus != null && RUNNING_STATUS.contains(parseStatus);
    }

    private void unavailable(BatchPrecheckVO vo, MeetingFile file, String reason) {
        BatchPrecheckVO.UnavailableFile item = new BatchPrecheckVO.UnavailableFile();
        item.setId(file.getId());
        item.setOriginalName(file.getOriginalName());
        item.setReason(reason);
        vo.getUnavailableFiles().add(item);
    }

    private BatchPrecheckVO.BatchFileVO batchFile(MeetingFile file, Integer duration) {
        BatchPrecheckVO.BatchFileVO item = new BatchPrecheckVO.BatchFileVO();
        item.setId(file.getId());
        item.setOriginalName(file.getOriginalName());
        item.setCategory(file.getCategory());
        item.setFileSize(file.getFileSize());
        item.setFileSizeText(sizeText(file.getFileSize()));
        item.setDurationSeconds(duration);
        item.setDurationText(duration == null ? "—" : durationText(duration));
        item.setStatus(file.getParseStatus());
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
        MeetingFile file = get(id);
        Meeting meeting = meetingService.getMeeting(file.getMeetingId());
        checkPermission(meeting, operatorId, file.getUploadedBy());
        deleteDisk(file);
        fileMapper.deleteById(id);

        if ("AUDIO".equals(file.getCategory()) && Objects.equals(meeting.getAudioPath(), file.getFilePath())) {
            MeetingFile latest = fileMapper.selectOne(Wrappers.<MeetingFile>lambdaQuery()
                    .eq(MeetingFile::getMeetingId, meeting.getId())
                    .eq(MeetingFile::getCategory, "AUDIO")
                    .orderByDesc(MeetingFile::getId)
                    .last("LIMIT 1"));
            meeting.setAudioPath(latest == null ? null : latest.getFilePath());
            meeting.setAudioName(latest == null ? null : latest.getOriginalName());
            meeting.setAudioSize(latest == null ? null : latest.getFileSize());
            meetingMapper.updateById(meeting);
        }
        auditService.record(operatorId, "FILE", "DELETE", id, "删除文件：" + file.getOriginalName());
    }

    private void deleteDisk(MeetingFile file) {
        try {
            Path dir = Paths.get(uploadDir).toAbsolutePath().normalize();
            Path target = dir.resolve(file.getStoredName()).normalize();
            if (target.startsWith(dir)) {
                Files.deleteIfExists(target);
            }
        } catch (IOException e) {
            // 磁盘删除失败不回滚数据库记录，避免文件列表永远删不掉
        }
    }

    private MeetingFile get(Long id) {
        MeetingFile file = fileMapper.selectById(id);
        if (file == null) {
            throw new BizException(404, "文件不存在");
        }
        return file;
    }

    private void checkPermission(Meeting meeting, Long operatorId, Long uploadedBy) {
        SysUser operator = operatorId == null ? null : userMapper.selectById(operatorId);
        if (operator == null) {
            throw new BizException(401, "操作人不存在");
        }
        boolean admin = "ADMIN".equals(operator.getRole());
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
        for (MeetingFile file : files) {
            FileVO vo = new FileVO();
            vo.setId(file.getId());
            vo.setMeetingId(file.getMeetingId());
            vo.setOriginalName(file.getOriginalName());
            vo.setFileSize(file.getFileSize());
            vo.setFileSizeText(sizeText(file.getFileSize()));
            vo.setFileExt(file.getFileExt());
            vo.setCategory(file.getCategory());
            vo.setTags(StringUtils.hasText(file.getTags())
                    ? Arrays.stream(file.getTags().split(",")).filter(StringUtils::hasText).toList()
                    : List.of());
            vo.setParseStatus(file.getParseStatus());
            vo.setTaskNo(file.getTaskNo());
            vo.setErrorMsg(file.getErrorMsg());
            vo.setUploadedBy(file.getUploadedBy());
            vo.setUploadedByName(file.getUploadedBy() == null ? null : names.get(file.getUploadedBy()));
            vo.setCreatedAt(file.getCreatedAt());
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
