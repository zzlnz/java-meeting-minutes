package com.zhanshuihua.meeting.file.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.asr.AsrEngineOptions;
import com.zhanshuihua.meeting.ai.asr.CloudTranscribeService;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.dto.AiTaskVO;
import com.zhanshuihua.meeting.ai.service.AiTaskService;
import com.zhanshuihua.meeting.common.AuditService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.PageResult;
import com.zhanshuihua.meeting.file.dto.BatchPrecheckVO;
import com.zhanshuihua.meeting.file.dto.FileForm;
import com.zhanshuihua.meeting.file.dto.FileVO;
import com.zhanshuihua.meeting.file.dto.UploadDuplicateCheckRequest;
import com.zhanshuihua.meeting.file.dto.UploadDuplicateCheckVO;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.mapper.MeetingMapper;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
public class FileService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final Set<String> EXT_WHITE_LIST = Set.of(
            "mp3", "m4a", "wav", "aac", "amr", "webm", "ogg", "mp4", "txt", "md");
    private static final Set<String> CLOUD_DIRECT_AUDIO_EXTS = Set.of(
            "mp3", "wav", "m4a", "aac", "amr", "ogg", "flac");
    private static final long CLOUD_ASR_DIRECT_MAX_BYTES = 4_500_000L;
    private static final Set<String> RUNNING_STATUS = Set.of(
            "QUEUED", "PARSING", "TRANSCRIBING", "EXTRACTING");
    private static final long MAX_TEXT_SIZE = 2L * 1024 * 1024;
    private static final int MAX_TAGS = 5;
    private static final int MAX_TAG_LENGTH = 20;
    private static final int MAX_BATCH_FILES = 10;
    private static final long MAX_BATCH_SIZE = 1024L * 1024 * 1024;
    private static final int MAX_BATCH_AUDIO_SECONDS = 3 * 60 * 60;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final MeetingFileMapper fileMapper;
    private final MeetingMapper meetingMapper;
    private final MeetingService meetingService;
    private final AiTaskService aiTaskService;
    private final SysUserMapper userMapper;
    private final AuditService auditService;
    private final FileContentReader contentReader;
    private final AiProperties aiProperties;
    private final ObjectProvider<CloudTranscribeService> cloudAsrProvider;

    public FileService(MeetingFileMapper fileMapper,
                       MeetingMapper meetingMapper,
                       MeetingService meetingService,
                       AiTaskService aiTaskService,
                       SysUserMapper userMapper,
                       AuditService auditService,
                       FileContentReader contentReader) {
        this(fileMapper, meetingMapper, meetingService, aiTaskService, userMapper,
                auditService, contentReader, new AiProperties(), null);
    }

    @Autowired
    public FileService(MeetingFileMapper fileMapper,
                       MeetingMapper meetingMapper,
                       MeetingService meetingService,
                       AiTaskService aiTaskService,
                       SysUserMapper userMapper,
                       AuditService auditService,
                       FileContentReader contentReader,
                       AiProperties aiProperties,
                       ObjectProvider<CloudTranscribeService> cloudAsrProvider) {
        this.fileMapper = fileMapper;
        this.meetingMapper = meetingMapper;
        this.meetingService = meetingService;
        this.aiTaskService = aiTaskService;
        this.userMapper = userMapper;
        this.auditService = auditService;
        this.contentReader = contentReader;
        this.aiProperties = aiProperties == null ? new AiProperties() : aiProperties;
        this.cloudAsrProvider = cloudAsrProvider;
    }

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

    public UploadDuplicateCheckVO checkDuplicates(Long meetingId,
                                                List<UploadDuplicateCheckRequest.FileCandidate> candidates,
                                                Long operatorId) {
        Meeting meeting = meetingService.getMeeting(meetingId);
        checkPermission(meeting, operatorId, null);
        return inspectDuplicates(meetingId, candidates);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<Long> upload(Long meetingId, MultipartFile[] files, Long uploadedBy) {
        return upload(meetingId, files, uploadedBy, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<Long> upload(Long meetingId, MultipartFile[] files, Long uploadedBy, boolean force) {
        Meeting meeting = meetingService.getMeeting(meetingId);
        checkPermission(meeting, uploadedBy, null);
        if (files == null || files.length == 0) {
            throw new BizException("请选择文件");
        }
        List<PreparedUpload> preparedList = new ArrayList<>(files.length);
        List<UploadDuplicateCheckRequest.FileCandidate> candidates = new ArrayList<>(files.length);
        for (MultipartFile uploadFile : files) {
            PreparedUpload prepared = prepareUpload(uploadFile);
            preparedList.add(prepared);

            UploadDuplicateCheckRequest.FileCandidate candidate = new UploadDuplicateCheckRequest.FileCandidate();
            candidate.setOriginalName(prepared.originalName);
            candidate.setFileSize(uploadFile.getSize());
            candidate.setContentHash(prepared.contentHash);
            candidates.add(candidate);
        }

        if (!force) {
            UploadDuplicateCheckVO check = inspectDuplicates(meetingId, candidates);
            if (check.isHasDuplicates()) {
                throw new BizException(409,
                        "检测到 " + check.getDuplicateCount() + " 个重复文件，请确认是否强制上传", check);
            }
        }

        List<Long> ids = new ArrayList<>(preparedList.size());
        for (PreparedUpload prepared : preparedList) {
            ids.add(savePreparedOne(meeting, prepared, uploadedBy));
        }
        auditService.record(uploadedBy, "FILE", "UPLOAD", meetingId,
                (force ? "强制上传 " : "上传 ") + ids.size() + " 个文件");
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
        int pendingAudioSeconds = 0;
        int pendingAudioCount = 0;
        int overSizeAudioCount = 0;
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
                if (StringUtils.hasText(file.getContent())) {
                    // 已有转写文本在批处理时会直接复用，不再重复调用 ASR
                    textChars += file.getContent().length();
                } else {
                    pendingAudioCount++;
                    pendingAudioSeconds += duration;
                    if (needsAudioTranscode(file)) {
                        overSizeAudioCount++;
                    }
                }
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
        vo.setPendingAudioCount(pendingAudioCount);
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

        CloudTranscribeService cloudAsr = cloudAsrProvider == null ? null : cloudAsrProvider.getIfAvailable();
        boolean asrCloud = cloudAsr != null && cloudAsr.isCloudAsrActive();
        int asr = 0;
        if (pendingAudioCount > 0) {
            asr = asrCloud
                    ? pendingAudioCount * 4 + (int) Math.ceil(pendingAudioSeconds * 0.022) + overSizeAudioCount * 5
                    : Math.max(1, (int) Math.ceil(pendingAudioSeconds * 0.45));
        }

        long estimatedChars = textChars + (long) pendingAudioSeconds * 4;
        int chunkSize = Math.max(1000, aiProperties.getLlm().getChunkSize());
        int chunks = vo.getEligibleCount() == 0 ? 0 : Math.max(1, (int) Math.ceil(estimatedChars / (double) chunkSize));
        int merges = vo.getEligibleCount() == 0 ? 0 : ((chunks > 1 ? 1 : 0) + (vo.getEligibleCount() > 1 ? 1 : 0));
        boolean llmCloud = "cloud".equalsIgnoreCase(aiProperties.getLlm().getProvider());
        int llm = vo.getEligibleCount() == 0 ? 0
                : (llmCloud ? chunks * 12 + merges * 8 + 2 : chunks * 24 + merges * 15 + 3);

        int baseTotal = vo.getEligibleCount() == 0 ? 0 : Math.max(5, asr + llm);
        int minSec = baseTotal == 0 ? 0 : Math.max(4, (int) Math.round(baseTotal * 0.8));
        int maxSec = baseTotal == 0 ? 0 : Math.max(minSec + 3, (int) Math.round(baseTotal * 1.25));
        vo.setEstimatedAsrSeconds(asr);
        vo.setEstimatedLlmSeconds(llm);
        vo.setEstimatedAsrText(pendingAudioCount == 0 ? "免转写" : "约 " + formatCompactSeconds(asr));
        vo.setEstimatedLlmText(llm == 0 ? "—" : "约 " + formatCompactSeconds(llm));
        vo.setEstimatedMinSeconds(minSec);
        vo.setEstimatedMaxSeconds(maxSec);
        vo.setEstimatedText(baseTotal == 0 ? "—" : formatDurationRange(minSec, maxSec));
        String asrDesc;
        if (cloudAsr != null) {
            asrDesc = cloudAsr.activeAsrLabel();
        } else if ("mock".equalsIgnoreCase(aiProperties.getAsr().getProvider())) {
            asrDesc = "模拟转写";
        } else if (aiProperties.getAsr().isForceLocal()) {
            String langLabel = AsrEngineOptions.localLanguageLabel(aiProperties.getAsr().getLanguage());
            asrDesc = langLabel.isEmpty() ? "本地 Whisper" : "本地 Whisper · " + langLabel;
        } else {
            asrDesc = "本地 Whisper";
        }
        String llmDesc = (llmCloud ? "云端 " : "本地 ") + aiProperties.getLlm().getModel();
        vo.setEngineSummary(asrDesc + " + " + llmDesc);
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
        String asrModel = file.getAsrModel();
        if ("TEXT".equals(file.getCategory())) {
            content = StringUtils.hasText(file.getContent()) ? file.getContent() : contentReader.readText(file);
        } else if (StringUtils.hasText(file.getContent())) {
            content = file.getContent();
        } else {
            var meeting = meetingService.getMeeting(file.getMeetingId());
            content = meeting.getTranscript();
            if (!StringUtils.hasText(asrModel)) {
                asrModel = meeting.getTranscriptModel();
            }
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", file.getId());
        data.put("fileName", file.getOriginalName());
        data.put("category", file.getCategory());
        data.put("contentSource", file.getContentSource());
        data.put("asrModel", asrModel);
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

    private PreparedUpload prepareUpload(MultipartFile uploadFile) {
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
        PreparedUpload prepared = new PreparedUpload();
        prepared.file = uploadFile;
        prepared.originalName = original;
        prepared.ext = ext;
        prepared.audio = audio;
        if (!audio) {
            try {
                prepared.textBytes = uploadFile.getBytes();
            } catch (IOException e) {
                throw new BizException("文字稿读取失败");
            }
            prepared.textContent = new String(prepared.textBytes, StandardCharsets.UTF_8);
            prepared.contentHash = sha256Text(prepared.textContent, prepared.textBytes);
        } else {
            try (InputStream in = uploadFile.getInputStream()) {
                prepared.contentHash = sha256Stream(in);
            } catch (IOException e) {
                throw new BizException("音频读取失败: " + e.getMessage());
            }
        }
        return prepared;
    }

    private Long savePreparedOne(Meeting meeting, PreparedUpload prepared, Long uploadedBy) {
        String storedName = UUID.randomUUID().toString().replace("-", "") + "." + prepared.ext;
        Path dir = Paths.get(uploadDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(dir);
            Path target = dir.resolve(storedName).normalize();
            if (!target.startsWith(dir)) {
                throw new BizException("非法文件名");
            }
            if (!prepared.audio) {
                Files.write(target, prepared.textBytes);
            } else {
                prepared.file.transferTo(target);
            }
        } catch (IOException e) {
            throw new BizException("文件保存失败: " + e.getMessage());
        }

        MeetingFile file = new MeetingFile();
        file.setMeetingId(meeting.getId());
        file.setOriginalName(prepared.originalName);
        file.setStoredName(storedName);
        file.setFilePath("uploads/" + storedName);
        file.setFileSize(prepared.file.getSize());
        file.setFileExt(prepared.ext);
        file.setCategory(prepared.audio ? "AUDIO" : "TEXT");
        file.setTags(prepared.audio ? "录音" : "文字稿");
        file.setParseStatus("UPLOADED");
        file.setContentHash(prepared.contentHash);
        file.setUploadedBy(uploadedBy);
        if (!prepared.audio) {
            file.setContent(prepared.textContent);
            file.setContentSource("MANUAL");
        }
        fileMapper.insert(file);

        // 同步会议当前输入，保持既有“AI 生成纪要”入口可用
        if (prepared.audio) {
            meeting.setAudioPath(file.getFilePath());
            meeting.setAudioName(prepared.originalName);
            meeting.setAudioSize(prepared.file.getSize());
        } else {
            meeting.setTranscript(file.getContent());
            meeting.setTranscriptSource("MANUAL");
        }
        meetingMapper.updateById(meeting);
        return file.getId();
    }

    private UploadDuplicateCheckVO inspectDuplicates(Long meetingId,
                                                     List<UploadDuplicateCheckRequest.FileCandidate> candidates) {
        UploadDuplicateCheckVO vo = new UploadDuplicateCheckVO();
        if (candidates == null || candidates.isEmpty()) {
            return vo;
        }
        vo.setTotalChecked(candidates.size());

        List<MeetingFile> sameMeetingFiles = fileMapper.selectList(
                Wrappers.<MeetingFile>lambdaQuery()
                        .eq(MeetingFile::getMeetingId, meetingId)
                        .orderByDesc(MeetingFile::getId));
        if (sameMeetingFiles == null) {
            sameMeetingFiles = List.of();
        }
        for (MeetingFile existing : sameMeetingFiles) {
            backfillMissingHash(existing);
        }

        Set<String> candidateHashes = candidates.stream()
                .map(UploadDuplicateCheckRequest.FileCandidate::getContentHash)
                .map(this::normalizeHash)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Map<String, MeetingFile> otherByCategoryAndHash = new HashMap<>();
        Map<Long, String> otherMeetingTitles = new HashMap<>();
        if (!candidateHashes.isEmpty()) {
            List<MeetingFile> otherFiles = fileMapper.selectList(
                    Wrappers.<MeetingFile>lambdaQuery()
                            .ne(MeetingFile::getMeetingId, meetingId)
                            .in(MeetingFile::getContentHash, candidateHashes)
                            .orderByDesc(MeetingFile::getId));
            if (otherFiles != null && !otherFiles.isEmpty()) {
                Set<Long> otherMeetingIds = new LinkedHashSet<>();
                for (MeetingFile other : otherFiles) {
                    if (Objects.equals(other.getMeetingId(), meetingId)) {
                        continue;
                    }
                    String hash = normalizeHash(other.getContentHash());
                    if (hash == null) {
                        continue;
                    }
                    otherByCategoryAndHash.putIfAbsent(categoryHashKey(other.getCategory(), hash), other);
                    if (other.getMeetingId() != null) {
                        otherMeetingIds.add(other.getMeetingId());
                    }
                }
                if (!otherMeetingIds.isEmpty()) {
                    List<Meeting> meetings = meetingMapper.selectBatchIds(otherMeetingIds);
                    if (meetings != null) {
                        for (Meeting m : meetings) {
                            if (m != null && m.getId() != null && StringUtils.hasText(m.getTitle())) {
                                otherMeetingTitles.put(m.getId(), m.getTitle());
                            }
                        }
                    }
                }
            }
        }

        List<PreparedCandidate> seenInBatch = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            UploadDuplicateCheckRequest.FileCandidate c = candidates.get(i);
            if (c == null || !StringUtils.hasText(c.getOriginalName())) {
                continue;
            }
            String fileName = c.getOriginalName().trim();
            String category = categoryOf(fileName);
            String catLabel = "TEXT".equals(category) ? "文字稿" : "录音";
            String hash = normalizeHash(c.getContentHash());
            String normName = normalizeFileName(fileName);

            UploadDuplicateCheckVO.DuplicateItem matched = null;

            // 1. 本会议同分类且内容指纹一致
            if (hash != null) {
                for (MeetingFile existing : sameMeetingFiles) {
                    if (Objects.equals(category, existing.getCategory())
                            && hash.equals(normalizeHash(existing.getContentHash()))) {
                        matched = duplicateItem(i, fileName, category, "SAME_CONTENT_IN_MEETING",
                                "与本会议已有" + catLabel + "《" + existing.getOriginalName() + "》内容完全相同",
                                existing, null);
                        break;
                    }
                }
            }

            // 2. 本会议同分类且同名
            if (matched == null) {
                for (MeetingFile existing : sameMeetingFiles) {
                    if (Objects.equals(category, existing.getCategory())
                            && normName.equals(normalizeFileName(existing.getOriginalName()))) {
                        String suffix = (hash != null && normalizeHash(existing.getContentHash()) != null)
                                ? "（内容有差异）" : "";
                        matched = duplicateItem(i, fileName, category, "SAME_NAME_IN_MEETING",
                                "本会议已存在同名" + catLabel + "《" + existing.getOriginalName() + "》" + suffix,
                                existing, null);
                        break;
                    }
                }
            }

            // 3. 其他会议同分类且内容指纹一致
            if (matched == null && hash != null) {
                MeetingFile other = otherByCategoryAndHash.get(categoryHashKey(category, hash));
                if (other != null) {
                    String otherTitle = otherMeetingTitles.getOrDefault(other.getMeetingId(),
                            "会议#" + other.getMeetingId());
                    matched = duplicateItem(i, fileName, category, "SAME_CONTENT_OTHER_MEETING",
                            "其他会议「" + otherTitle + "」已上传相同内容的" + catLabel + "《" + other.getOriginalName() + "》",
                            other, otherTitle);
                }
            }

            // 4. 本次多选文件内部重复
            if (matched == null) {
                for (PreparedCandidate prev : seenInBatch) {
                    if (!Objects.equals(category, prev.category)) {
                        continue;
                    }
                    if (hash != null && hash.equals(prev.hash)) {
                        matched = duplicateItem(i, fileName, category, "DUPLICATE_IN_BATCH",
                                "与本次同时选择的《" + prev.fileName + "》内容完全相同",
                                null, null);
                        break;
                    }
                    if (normName.equals(prev.normName)) {
                        matched = duplicateItem(i, fileName, category, "DUPLICATE_IN_BATCH",
                                "本次同时选择了同名文件《" + prev.fileName + "》",
                                null, null);
                        break;
                    }
                }
            }

            seenInBatch.add(new PreparedCandidate(fileName, normName, category, hash));
            if (matched != null) {
                vo.getDuplicates().add(matched);
            }
        }

        vo.setDuplicateCount(vo.getDuplicates().size());
        vo.setHasDuplicates(!vo.getDuplicates().isEmpty());
        return vo;
    }

    private void backfillMissingHash(MeetingFile existing) {
        if (existing == null || StringUtils.hasText(existing.getContentHash())) {
            return;
        }
        String computed = null;
        try {
            if ("TEXT".equals(existing.getCategory())) {
                if (StringUtils.hasText(existing.getContent())) {
                    computed = sha256Text(existing.getContent(), null);
                } else if (contentReader != null && StringUtils.hasText(existing.getStoredName())) {
                    Path path = contentReader.resolve(existing);
                    if (Files.isRegularFile(path)) {
                        byte[] bytes = Files.readAllBytes(path);
                        computed = sha256Text(new String(bytes, StandardCharsets.UTF_8), bytes);
                    }
                }
            } else if ("AUDIO".equals(existing.getCategory())
                    && contentReader != null && StringUtils.hasText(existing.getStoredName())) {
                Path path = contentReader.resolve(existing);
                if (Files.isRegularFile(path)) {
                    try (InputStream in = Files.newInputStream(path)) {
                        computed = sha256Stream(in);
                    }
                }
            }
        } catch (Exception ignored) {
            // 历史数据磁盘缺失或读取异常不阻塞查重
        }
        if (StringUtils.hasText(computed)) {
            existing.setContentHash(computed);
            try {
                fileMapper.updateById(existing);
            } catch (Exception ignored) {
                // 单测或只读场景不影响查重结果
            }
        }
    }

    private UploadDuplicateCheckVO.DuplicateItem duplicateItem(int index, String fileName, String category,
                                                              String matchType, String reason,
                                                              MeetingFile existing, String existingMeetingTitle) {
        UploadDuplicateCheckVO.DuplicateItem item = new UploadDuplicateCheckVO.DuplicateItem();
        item.setIndex(index);
        item.setFileName(fileName);
        item.setCategory(category);
        item.setMatchType(matchType);
        item.setReason(reason);
        if (existing != null) {
            item.setExistingFileId(existing.getId());
            item.setExistingFileName(existing.getOriginalName());
            item.setExistingMeetingId(existing.getMeetingId());
            item.setExistingMeetingTitle(existingMeetingTitle);
            if (existing.getCreatedAt() != null) {
                item.setExistingCreatedAt(existing.getCreatedAt().format(TIME_FMT));
            }
        }
        return item;
    }

    static String sha256Text(String text, byte[] rawBytes) {
        if (text != null) {
            String stripped = text;
            while (!stripped.isEmpty() && stripped.charAt(0) == '\uFEFF') {
                stripped = stripped.substring(1);
            }
            String normalized = stripped.replace("\r\n", "\n").replace('\r', '\n').trim();
            if (!normalized.isEmpty()) {
                return sha256Bytes(normalized.getBytes(StandardCharsets.UTF_8));
            }
        }
        return sha256Bytes(rawBytes == null ? new byte[0] : rawBytes);
    }

    static String sha256Stream(InputStream in) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                md.update(buffer, 0, read);
            }
            return toHex(md.digest());
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String sha256Bytes(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return toHex(md.digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String toHex(byte[] digest) {
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(Character.forDigit((b >>> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private String normalizeHash(String hash) {
        if (!StringUtils.hasText(hash)) {
            return null;
        }
        return hash.trim().toLowerCase(Locale.ROOT);
    }

    private String categoryOf(String fileName) {
        String ext = extensionOf(fileName);
        return ("txt".equals(ext) || "md".equals(ext)) ? "TEXT" : "AUDIO";
    }

    private String normalizeFileName(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    private String categoryHashKey(String category, String hash) {
        return (category == null ? "" : category) + "::" + hash;
    }

    private static class PreparedUpload {
        MultipartFile file;
        String originalName;
        String ext;
        boolean audio;
        byte[] textBytes;
        String textContent;
        String contentHash;
    }

    private record PreparedCandidate(String fileName, String normName, String category, String hash) {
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

    private boolean needsAudioTranscode(MeetingFile file) {
        if (file.getFileSize() != null && file.getFileSize() > CLOUD_ASR_DIRECT_MAX_BYTES) {
            return true;
        }
        String ext = file.getFileExt() == null ? "" : file.getFileExt().trim().toLowerCase();
        return !CLOUD_DIRECT_AUDIO_EXTS.contains(ext);
    }

    private String formatCompactSeconds(int seconds) {
        if (seconds <= 0) {
            return "0 秒";
        }
        if (seconds < 60) {
            return seconds + " 秒";
        }
        int minutes = seconds / 60;
        int rest = seconds % 60;
        return rest == 0 ? minutes + " 分钟" : minutes + " 分 " + rest + " 秒";
    }

    private String formatDurationRange(int minSec, int maxSec) {
        if (maxSec < 90) {
            return "约 " + minSec + "–" + maxSec + " 秒";
        }
        if (maxSec < 180) {
            return "约 " + formatCompactSeconds(minSec) + "–" + formatCompactSeconds(maxSec);
        }
        int minMinutes = Math.max(1, (int) Math.floor(minSec / 60.0));
        int maxMinutes = Math.max(minMinutes, (int) Math.ceil(maxSec / 60.0));
        return minMinutes == maxMinutes
                ? "约 " + minMinutes + " 分钟"
                : "约 " + minMinutes + "–" + maxMinutes + " 分钟";
    }

    private int estimateAudioSeconds(Long size) {
        if (size == null || size <= 0) {
            return 0;
        }
        // 会议常见 48kbps MP3 约 6KB/s
        return (int) Math.max(1, size / 6000);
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
            vo.setAsrModel(file.getAsrModel());
            vo.setHasContent(StringUtils.hasText(file.getContent()));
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
