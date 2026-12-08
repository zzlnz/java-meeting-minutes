package com.zhanshuihua.meeting.meeting.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.PageResult;
import com.zhanshuihua.meeting.meeting.dto.MeetingForm;
import com.zhanshuihua.meeting.meeting.dto.MeetingVO;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.entity.MeetingParticipant;
import com.zhanshuihua.meeting.meeting.mapper.MeetingMapper;
import com.zhanshuihua.meeting.meeting.mapper.MeetingParticipantMapper;
import com.zhanshuihua.meeting.minutes.entity.MeetingMinutes;
import com.zhanshuihua.meeting.minutes.mapper.MeetingMinutesMapper;
import com.zhanshuihua.meeting.notify.service.NotifyService;
import com.zhanshuihua.meeting.org.entity.SysDept;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysDeptMapper;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MeetingService {

    /** 允许的状态流转，写死成表，越权流转直接抛错 */
    private static final Map<String, Set<String>> TRANSITIONS = Map.of(
            "DRAFT", Set.of("ONGOING", "CANCELLED"),
            "ONGOING", Set.of("FINISHED", "CANCELLED"),
            "FINISHED", Set.of("MINUTES_PENDING", "PUBLISHED", "CANCELLED"),
            "MINUTES_PENDING", Set.of("PUBLISHED"),
            "PUBLISHED", Set.of()
    );

    private static final Set<String> EXT_WHITE_LIST = Set.of("mp3", "m4a", "wav", "aac", "amr", "txt");

    private final MeetingMapper meetingMapper;
    private final MeetingParticipantMapper participantMapper;
    private final MeetingMinutesMapper minutesMapper;
    private final SysUserMapper userMapper;
    private final SysDeptMapper deptMapper;
    private final NotifyService notifyService;

    @Value("${meeting.upload-dir:./uploads}")
    private String uploadDir;

    public PageResult<MeetingVO> page(long page, long size, String status, String keyword, Long deptId) {
        List<String> statuses = StringUtils.hasText(status)
                ? Arrays.stream(status.split(",")).map(String::trim).filter(StringUtils::hasText).toList()
                : List.of();
        List<Long> deptIds = deptId == null ? List.of() : List.of(deptId);

        long safePage = Math.max(page, 1);
        long safeSize = Math.min(Math.max(size, 1), 100);
        IPage<Meeting> pageResult = meetingMapper.searchMeetings(
                new Page<>(safePage, safeSize), statuses, deptIds,
                StringUtils.hasText(keyword) ? keyword.trim() : null,
                null, null, "startDesc");
        return PageResult.of(pageResult.getTotal(), pageResult.getCurrent(),
                pageResult.getSize(), toVOList(pageResult.getRecords()));
    }

    public MeetingVO detail(Long id) {
        return toVOList(List.of(getMeeting(id))).get(0);
    }

    public Meeting getMeeting(Long id) {
        Meeting meeting = meetingMapper.selectById(id);
        if (meeting == null) {
            throw new BizException(404, "会议不存在");
        }
        return meeting;
    }

    /** 供 AI 任务等模块复用：校验当前操作人是否有权管理该会议 */
    public void assertCanManage(Long meetingId, Long operatorId) {
        checkManagePermission(getMeeting(meetingId), operatorId);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(MeetingForm form, Long organizerId) {
        validateMeetingForm(form);
        SysUser organizer = userMapper.selectById(organizerId);
        if (organizer == null) {
            throw new BizException(400, "发起人不存在");
        }
        Meeting meeting = new Meeting();
        meeting.setTitle(form.getTitle().trim());
        meeting.setOrganizerId(organizerId);
        meeting.setDeptId(form.getDeptId());
        meeting.setStartTime(form.getStartTime());
        // 结束时间不通过表单填写，会议结束时由 changeStatus 自动记录
        meeting.setEndTime(null);
        meeting.setLocation(trimToNull(form.getLocation()));
        meeting.setTemplateType(normalizeTemplate(form.getTemplateType()));
        meeting.setStatus("DRAFT");
        meetingMapper.insert(meeting);

        saveParticipants(meeting.getId(), form.getParticipantIds());
        return meeting.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, MeetingForm form, Long userId) {
        Meeting meeting = getMeeting(id);
        if ("PUBLISHED".equals(meeting.getStatus())) {
            throw new BizException(403, "已发布的会议不能修改");
        }
        checkManagePermission(meeting, userId);
        validateMeetingForm(form);
        if (meeting.getEndTime() != null && !form.getStartTime().isBefore(meeting.getEndTime())) {
            throw new BizException(400, "开始时间必须早于实际结束时间");
        }
        meeting.setTitle(form.getTitle().trim());
        if (form.getDeptId() != null) {
            meeting.setDeptId(form.getDeptId());
        }
        meeting.setStartTime(form.getStartTime());
        // 结束时间由“结束会议”自动记录，编辑会议信息时不允许覆盖
        meeting.setLocation(trimToNull(form.getLocation()));
        meeting.setTemplateType(normalizeTemplate(form.getTemplateType()));
        meetingMapper.updateById(meeting);

        if (form.getParticipantIds() != null) {
            saveParticipants(id, form.getParticipantIds());
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, Long operatorId) {
        Meeting meeting = getMeeting(id);
        checkManagePermission(meeting, operatorId);
        if (!"DRAFT".equals(meeting.getStatus()) && !"CANCELLED".equals(meeting.getStatus())) {
            throw new BizException("只有草稿或已取消的会议可以删除");
        }
        participantMapper.delete(Wrappers.<MeetingParticipant>lambdaQuery()
                .eq(MeetingParticipant::getMeetingId, id));
        meetingMapper.deleteById(id);
    }

    private void checkManagePermission(Meeting meeting, Long userId) {
        if (userId == null) {
            throw new BizException(400, "缺少操作人");
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(404, "操作人不存在");
        }
        if (!"ADMIN".equals(user.getRole())
                && !Objects.equals(meeting.getOrganizerId(), userId)) {
            throw new BizException(403, "只有会议组织者或管理员可以修改会议信息");
        }
    }

    private void validateMeetingForm(MeetingForm form) {
        if (form.getStartTime() == null) {
            throw new BizException(400, "请选择开始时间");
        }
        if (form.getEndTime() != null && !form.getEndTime().isAfter(form.getStartTime())) {
            throw new BizException(400, "结束时间必须晚于开始时间");
        }
        if (form.getLocation() != null && form.getLocation().trim().length() > 128) {
            throw new BizException(400, "会议地点不能超过 128 字");
        }
    }

    private String trimToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.trim();
    }

    private String normalizeTemplate(String type) {
        if (!StringUtils.hasText(type)) {
            return "GENERAL";
        }
        String normalizedTemplate = type.trim().toUpperCase();
        return switch (normalizedTemplate) {
            case "REVIEW", "WEEKLY", "ONE_ON_ONE", "RETRO" -> normalizedTemplate;
            default -> "GENERAL";
        };
    }

    @Transactional(rollbackFor = Exception.class)
    public void changeStatus(Long id, String target, Long operatorId) {
        Meeting meeting = getMeeting(id);
        checkManagePermission(meeting, operatorId);
        Set<String> allowed = TRANSITIONS.getOrDefault(meeting.getStatus(), Set.of());
        if (!allowed.contains(target)) {
            throw new BizException("状态不允许从 " + meeting.getStatus() + " 变为 " + target);
        }
        LocalDateTime now = LocalDateTime.now();
        List<Long> finishedRecipients = new ArrayList<>();
        meeting.setStatus(target);
        if ("ONGOING".equals(target)
                && (meeting.getStartTime() == null || now.isBefore(meeting.getStartTime()))) {
            // 提前开始时，把开始时间修正为实际点击时间，避免结束时间早于开始时间
            meeting.setStartTime(now);
        }
        if ("FINISHED".equals(target)) {
            // 点击“结束会议”时记录实际结束时间；这是唯一的写入入口
            if (meeting.getStartTime() != null && now.isBefore(meeting.getStartTime())) {
                meeting.setStartTime(now);
            }
            meeting.setEndTime(now);
            if (meeting.getOrganizerId() != null) {
                finishedRecipients.add(meeting.getOrganizerId());
            }
            participantUsers(id).forEach(u -> finishedRecipients.add(u.getId()));
            // 已经写好纪要草稿的会议，结束后直接进入“纪要待确认”，少一步操作
            long draftCount = minutesMapper.selectCount(Wrappers.<MeetingMinutes>lambdaQuery()
                    .eq(MeetingMinutes::getMeetingId, id)
                    .eq(MeetingMinutes::getConfirmStatus, "DRAFT"));
            if (draftCount > 0) {
                meeting.setStatus("MINUTES_PENDING");
            }
        }
        meetingMapper.updateById(meeting);
        if ("FINISHED".equals(target)) {
            finishedRecipients.stream().distinct().forEach(uid ->
                    notifyService.send(uid, "MEETING_FINISHED",
                            "会议已结束", "「" + meeting.getTitle() + "」已结束，等待纪要确认",
                            "MEETING", meeting.getId()));
        }
    }

    /**
     * 上传录音或文字稿。txt 直接写进 transcript，音频存盘后等 ASR。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> upload(Long id, MultipartFile file, Long operatorId) {
        Meeting meeting = getMeeting(id);
        checkManagePermission(meeting, operatorId);
        if (file == null || file.isEmpty()) {
            throw new BizException("文件为空");
        }
        String original = StringUtils.hasText(file.getOriginalFilename())
                ? file.getOriginalFilename() : "unknown";
        String ext = extensionOf(original);
        if (!EXT_WHITE_LIST.contains(ext)) {
            throw new BizException("只支持 mp3 / m4a / wav / aac / amr / txt");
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

        if ("txt".equals(ext)) {
            try {
                meeting.setTranscript(new String(file.getBytes(), StandardCharsets.UTF_8));
                meeting.setTranscriptSource("MANUAL");
            } catch (IOException e) {
                throw new BizException("文字稿读取失败");
            }
        } else {
            meeting.setAudioPath("uploads/" + storedName);
            meeting.setAudioName(original);
            meeting.setAudioSize(file.getSize());
        }
        meetingMapper.updateById(meeting);

        return Map.of(
                "storedName", storedName,
                "originalName", original,
                "size", file.getSize(),
                "type", "txt".equals(ext) ? "TEXT" : "AUDIO"
        );
    }

    /**
     * AI 任务成功后回写转写文本。
     * 上传录音只准备素材，不推进会议状态；会议结束仍由「结束会议」控制。
     */
    public void applyTranscript(Long meetingId, String transcript, String source) {
        applyTranscript(meetingId, transcript, source, null);
    }

    public void applyTranscript(Long meetingId, String transcript, String source, String asrModel) {
        Meeting meeting = getMeeting(meetingId);
        if (!StringUtils.hasText(meeting.getTranscript())) {
            meeting.setTranscript(transcript);
            meeting.setTranscriptSource(source);
            meeting.setTranscriptModel(asrModel);
            meetingMapper.updateById(meeting);
        }
    }

    /** 覆写会议转写全文（用于多文件批量归并或显式解析新文件后同步全文），不推进会议状态。 */
    public void replaceTranscript(Long meetingId, String transcript, String source) {
        replaceTranscript(meetingId, transcript, source, null);
    }

    public void replaceTranscript(Long meetingId, String transcript, String source, String asrModel) {
        if (!StringUtils.hasText(transcript)) {
            return;
        }
        Meeting meeting = getMeeting(meetingId);
        String prevModel = meeting.getTranscriptModel();
        meeting.setTranscript(transcript);
        meeting.setTranscriptSource(source);
        meeting.setTranscriptModel(asrModel);
        meetingMapper.updateById(meeting);
        if (asrModel == null && StringUtils.hasText(prevModel)) {
            meetingMapper.update(null, Wrappers.<Meeting>lambdaUpdate()
                    .eq(Meeting::getId, meetingId)
                    .set(Meeting::getTranscriptModel, null));
        }
    }

    /** 单独取转写全文，避免会议列表接口把大字段带出来 */
    public Map<String, Object> transcript(Long id) {
        Meeting meeting = getMeeting(id);
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("meetingId", id);
        data.put("transcript", meeting.getTranscript());
        data.put("source", meeting.getTranscriptSource());
        data.put("asrModel", meeting.getTranscriptModel());
        return data;
    }

    /** 参会人列表，AI 人名对齐白名单用 */
    public List<SysUser> participantUsers(Long meetingId) {
        List<MeetingParticipant> parts = participantMapper.selectList(
                Wrappers.<MeetingParticipant>lambdaQuery().eq(MeetingParticipant::getMeetingId, meetingId));
        Set<Long> ids = parts.stream().map(MeetingParticipant::getUserId).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return List.of();
        }
        return userMapper.selectBatchIds(ids);
    }

    /**
     * 纪要草稿落库后进入“纪要待确认”。只允许从 FINISHED 进入，
     * 未结束的会议保持原状态，避免绕过结束会议。
     */
    public void markMinutesPending(Long meetingId) {
        Meeting meeting = getMeeting(meetingId);
        if ("FINISHED".equals(meeting.getStatus())) {
            meeting.setStatus("MINUTES_PENDING");
            meetingMapper.updateById(meeting);
        }
    }

    public void markPublished(Long meetingId) {
        Meeting meeting = getMeeting(meetingId);
        meeting.setStatus("PUBLISHED");
        meetingMapper.updateById(meeting);
    }

    private void saveParticipants(Long meetingId, List<Long> userIds) {
        participantMapper.delete(Wrappers.<MeetingParticipant>lambdaQuery()
                .eq(MeetingParticipant::getMeetingId, meetingId));
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        for (Long userId : userIds.stream().filter(Objects::nonNull).distinct().toList()) {
            MeetingParticipant participant = new MeetingParticipant();
            participant.setMeetingId(meetingId);
            participant.setUserId(userId);
            participant.setAttendType("REQUIRED");
            participantMapper.insert(participant);
        }
    }

    private String extensionOf(String filename) {
        int idx = filename.lastIndexOf('.');
        return idx < 0 ? "" : filename.substring(idx + 1).toLowerCase();
    }

    private List<MeetingVO> toVOList(List<Meeting> meetings) {
        if (meetings.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> meetingIds = meetings.stream().map(Meeting::getId).collect(Collectors.toSet());
        List<MeetingParticipant> parts = participantMapper.selectList(
                Wrappers.<MeetingParticipant>lambdaQuery().in(MeetingParticipant::getMeetingId, meetingIds));
        Map<Long, List<MeetingParticipant>> partsByMeeting = parts.stream()
                .collect(Collectors.groupingBy(MeetingParticipant::getMeetingId));

        Set<Long> userIds = new HashSet<>();
        meetings.forEach(meeting -> {
            if (meeting.getOrganizerId() != null) {
                userIds.add(meeting.getOrganizerId());
            }
        });
        parts.forEach(participant -> userIds.add(participant.getUserId()));

        Map<Long, String> userNames = userIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(SysUser::getId, SysUser::getName, (a, b) -> a));

        Set<Long> deptIds = meetings.stream().map(Meeting::getDeptId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> deptNames = deptIds.isEmpty() ? Collections.emptyMap()
                : deptMapper.selectBatchIds(deptIds).stream()
                        .collect(Collectors.toMap(SysDept::getId, SysDept::getName, (a, b) -> a));

        List<MeetingVO> result = new ArrayList<>();
        for (Meeting meeting : meetings) {
            MeetingVO vo = new MeetingVO();
            vo.setId(meeting.getId());
            vo.setTitle(meeting.getTitle());
            vo.setOrganizerId(meeting.getOrganizerId());
            vo.setOrganizerName(meeting.getOrganizerId() == null ? null : userNames.get(meeting.getOrganizerId()));
            vo.setDeptId(meeting.getDeptId());
            vo.setDeptName(meeting.getDeptId() == null ? null : deptNames.get(meeting.getDeptId()));
            vo.setStartTime(meeting.getStartTime());
            vo.setEndTime(meeting.getEndTime());
            vo.setLocation(meeting.getLocation());
            vo.setStatus(meeting.getStatus());
            vo.setTemplateType(normalizeTemplate(meeting.getTemplateType()));
            vo.setAudioName(meeting.getAudioName());
            vo.setAudioSize(meeting.getAudioSize());
            vo.setHasAudio(StringUtils.hasText(meeting.getAudioPath()));
            vo.setHasTranscript(StringUtils.hasText(meeting.getTranscript()));
            vo.setTranscriptSource(meeting.getTranscriptSource());
            vo.setTranscriptModel(meeting.getTranscriptModel());
            vo.setCreatedAt(meeting.getCreatedAt());

            List<MeetingParticipant> ps = partsByMeeting.getOrDefault(meeting.getId(), List.of());
            vo.setParticipantIds(ps.stream().map(MeetingParticipant::getUserId).toList());
            vo.setParticipantNames(ps.stream()
                    .map(participant -> userNames.getOrDefault(participant.getUserId(), "未知"))
                    .toList());
            result.add(vo);
        }
        return result;
    }
}
