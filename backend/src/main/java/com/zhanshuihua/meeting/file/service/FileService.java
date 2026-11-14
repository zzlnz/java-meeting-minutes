package com.zhanshuihua.meeting.file.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zhanshuihua.meeting.ai.dto.AiTaskVO;
import com.zhanshuihua.meeting.ai.service.AiTaskService;
import com.zhanshuihua.meeting.common.AuditService;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.PageResult;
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

    private static final Set<String> EXT_WHITE_LIST = Set.of("mp3", "m4a", "wav", "aac", "amr", "txt");
    private static final long MAX_TEXT_SIZE = 2L * 1024 * 1024;
    private static final int MAX_TAGS = 5;
    private static final int MAX_TAG_LENGTH = 20;

    private final MeetingFileMapper fileMapper;
    private final MeetingMapper meetingMapper;
    private final MeetingService meetingService;
    private final AiTaskService aiTaskService;
    private final SysUserMapper userMapper;
    private final AuditService auditService;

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
        if ("PARSING".equals(f.getParseStatus())) {
            throw new BizException(409, "该文件正在解析中");
        }
        if ("AUDIO".equals(f.getCategory())) {
            m.setAudioPath(f.getFilePath());
            m.setAudioName(f.getOriginalName());
            m.setAudioSize(f.getFileSize());
            meetingMapper.updateById(m);
        } else {
            m.setTranscript(readText(f));
            m.setTranscriptSource("MANUAL");
            meetingMapper.updateById(m);
        }
        AiTaskVO task = aiTaskService.create(m.getId());
        f.setParseStatus("PARSING");
        f.setTaskNo(task.getTaskNo());
        f.setErrorMsg(null);
        fileMapper.updateById(f);
        auditService.record(operatorId, "FILE", "PARSE", id, "开始解析：" + f.getOriginalName());
        return task;
    }

    /** 音频在线播放：返回磁盘文件路径，非音频或文件不存在时报错 */
    public Path previewPath(Long id) {
        MeetingFile f = get(id);
        if (!"AUDIO".equals(f.getCategory())) {
            throw new BizException("只有录音文件支持在线播放");
        }
        Path dir = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path target = dir.resolve(f.getStoredName()).normalize();
        if (!target.startsWith(dir) || !Files.exists(target)) {
            throw new BizException(404, "文件不存在或已被删除");
        }
        return target;
    }

    /** 文字稿预览：TEXT 读文件，AUDIO 返回会议转写全文 */
    public Map<String, Object> text(Long id) {
        MeetingFile f = get(id);
        String content;
        if ("TEXT".equals(f.getCategory())) {
            content = readText(f);
        } else {
            Meeting m = meetingService.getMeeting(f.getMeetingId());
            content = m.getTranscript();
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", f.getId());
        data.put("fileName", f.getOriginalName());
        data.put("category", f.getCategory());
        data.put("content", content == null ? "" : content);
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
        fileMapper.insert(f);

        // 同步会议当前输入，保持既有“AI 生成纪要”入口可用
        if (audio) {
            m.setAudioPath(f.getFilePath());
            m.setAudioName(original);
            m.setAudioSize(file.getSize());
        } else {
            try {
                m.setTranscript(new String(file.getBytes(), StandardCharsets.UTF_8));
                m.setTranscriptSource("MANUAL");
            } catch (IOException e) {
                throw new BizException("文字稿读取失败");
            }
        }
        meetingMapper.updateById(m);
        return f.getId();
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

    private String readText(MeetingFile f) {
        Path dir = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path target = dir.resolve(f.getStoredName()).normalize();
        if (!target.startsWith(dir)) {
            throw new BizException("文件路径非法");
        }
        try {
            return Files.readString(target, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new BizException("读取文字稿失败，请重新上传");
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
