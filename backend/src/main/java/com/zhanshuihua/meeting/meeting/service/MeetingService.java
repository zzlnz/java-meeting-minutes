package com.zhanshuihua.meeting.meeting.service;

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
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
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
        var qw = Wrappers.<Meeting>lambdaQuery();
        if (StringUtils.hasText(status)) {
            qw.eq(Meeting::getStatus, status.trim());
        }
        if (deptId != null) {
            qw.eq(Meeting::getDeptId, deptId);
        }
        if (StringUtils.hasText(keyword)) {
            qw.like(Meeting::getTitle, keyword.trim());
        }
        qw.orderByDesc(Meeting::getStartTime).orderByDesc(Meeting::getId);

        Page<Meeting> p = meetingMapper.selectPage(new Page<>(page, size), qw);
        return PageResult.of(p.getTotal(), p.getCurrent(), p.getSize(), toVOList(p.getRecords()));
    }

    public MeetingVO detail(Long id) {
        return toVOList(List.of(getMeeting(id))).get(0);
    }

    public Meeting getMeeting(Long id) {
        Meeting m = meetingMapper.selectById(id);
        if (m == null) {
            throw new BizException(404, "会议不存在");
        }
        return m;
    }

    public Long create(MeetingForm form, Long organizerId) {
        validateMeetingForm(form);
        Meeting m = new Meeting();
        m.setTitle(form.getTitle().trim());
        Long orgId = organizerId != null ? organizerId : form.getOrganizerId();
        m.setOrganizerId(orgId == null ? 1L : orgId);
        m.setDeptId(form.getDeptId());
        m.setStartTime(form.getStartTime());
        // 结束时间不通过表单填写，会议结束时由 changeStatus 自动记录
        m.setEndTime(null);
        m.setLocation(trimToNull(form.getLocation()));
        m.setTemplateType(normalizeTemplate(form.getTemplateType()));
        m.setStatus("DRAFT");
        meetingMapper.insert(m);

        saveParticipants(m.getId(), form.getParticipantIds());
        return m.getId();
    }

    public void update(Long id, MeetingForm form, Long userId) {
        Meeting m = getMeeting(id);
        if ("PUBLISHED".equals(m.getStatus())) {
            throw new BizException(403, "已发布的会议不能修改");
        }
        checkManagePermission(m, userId);
        validateMeetingForm(form);
        if (m.getEndTime() != null && !form.getStartTime().isBefore(m.getEndTime())) {
            throw new BizException(400, "开始时间必须早于实际结束时间");
        }
        m.setTitle(form.getTitle().trim());
        if (form.getDeptId() != null) {
            m.setDeptId(form.getDeptId());
        }
        m.setStartTime(form.getStartTime());
        // 结束时间由“结束会议”自动记录，编辑会议信息时不允许覆盖
        m.setLocation(trimToNull(form.getLocation()));
        m.setTemplateType(normalizeTemplate(form.getTemplateType()));
        meetingMapper.updateById(m);

        if (form.getParticipantIds() != null) {
            saveParticipants(id, form.getParticipantIds());
        }
    }

    public void delete(Long id, Long operatorId) {
        Meeting m = getMeeting(id);
        checkManagePermission(m, operatorId);
        if (!"DRAFT".equals(m.getStatus()) && !"CANCELLED".equals(m.getStatus())) {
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
        String v = type.trim().toUpperCase();
        return switch (v) {
            case "REVIEW", "WEEKLY", "ONE_ON_ONE", "RETRO" -> v;
            default -> "GENERAL";
        };
    }

    public void changeStatus(Long id, String target, Long operatorId) {
        Meeting m = getMeeting(id);
        checkManagePermission(m, operatorId);
        Set<String> allowed = TRANSITIONS.getOrDefault(m.getStatus(), Set.of());
        if (!allowed.contains(target)) {
            throw new BizException("状态不允许从 " + m.getStatus() + " 变为 " + target);
        }
        LocalDateTime now = LocalDateTime.now();
        List<Long> finishedRecipients = new ArrayList<>();
        m.setStatus(target);
        if ("ONGOING".equals(target)
                && (m.getStartTime() == null || now.isBefore(m.getStartTime()))) {
            // 提前开始时，把开始时间修正为实际点击时间，避免结束时间早于开始时间
            m.setStartTime(now);
        }
        if ("FINISHED".equals(target)) {
            // 点击“结束会议”时记录实际结束时间；这是唯一的写入入口
            if (m.getStartTime() != null && now.isBefore(m.getStartTime())) {
                m.setStartTime(now);
            }
            m.setEndTime(now);
            if (m.getOrganizerId() != null) {
                finishedRecipients.add(m.getOrganizerId());
            }
            participantUsers(id).forEach(u -> finishedRecipients.add(u.getId()));
            // 已经写好纪要草稿的会议，结束后直接进入“纪要待确认”，少一步操作
            long draftCount = minutesMapper.selectCount(Wrappers.<MeetingMinutes>lambdaQuery()
                    .eq(MeetingMinutes::getMeetingId, id)
                    .eq(MeetingMinutes::getConfirmStatus, "DRAFT"));
            if (draftCount > 0) {
                m.setStatus("MINUTES_PENDING");
            }
        }
        meetingMapper.updateById(m);
        if ("FINISHED".equals(target)) {
            finishedRecipients.stream().distinct().forEach(uid ->
                    notifyService.send(uid, "MEETING_FINISHED",
                            "会议已结束", "「" + m.getTitle() + "」已结束，等待纪要确认",
                            "MEETING", m.getId()));
        }
    }

    /**
     * 上传录音或文字稿。txt 直接写进 transcript，音频存盘后等 ASR。
     */
    public Map<String, Object> upload(Long id, MultipartFile file) {
        Meeting m = getMeeting(id);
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
                m.setTranscript(new String(file.getBytes(), StandardCharsets.UTF_8));
                m.setTranscriptSource("MANUAL");
            } catch (IOException e) {
                throw new BizException("文字稿读取失败");
            }
        } else {
            m.setAudioPath("uploads/" + storedName);
            m.setAudioName(original);
            m.setAudioSize(file.getSize());
        }
        meetingMapper.updateById(m);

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
        Meeting m = getMeeting(meetingId);
        if (!StringUtils.hasText(m.getTranscript())) {
            m.setTranscript(transcript);
            m.setTranscriptSource(source);
            meetingMapper.updateById(m);
        }
    }

    /** 单独取转写全文，避免会议列表接口把大字段带出来 */
    public Map<String, Object> transcript(Long id) {
        Meeting m = getMeeting(id);
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("meetingId", id);
        data.put("transcript", m.getTranscript());
        data.put("source", m.getTranscriptSource());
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
        Meeting m = getMeeting(meetingId);
        if ("FINISHED".equals(m.getStatus())) {
            m.setStatus("MINUTES_PENDING");
            meetingMapper.updateById(m);
        }
    }

    public void markPublished(Long meetingId) {
        Meeting m = getMeeting(meetingId);
        m.setStatus("PUBLISHED");
        meetingMapper.updateById(m);
    }

    private void saveParticipants(Long meetingId, List<Long> userIds) {
        participantMapper.delete(Wrappers.<MeetingParticipant>lambdaQuery()
                .eq(MeetingParticipant::getMeetingId, meetingId));
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        for (Long userId : userIds.stream().filter(Objects::nonNull).distinct().toList()) {
            MeetingParticipant p = new MeetingParticipant();
            p.setMeetingId(meetingId);
            p.setUserId(userId);
            p.setAttendType("REQUIRED");
            participantMapper.insert(p);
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
        meetings.forEach(m -> {
            if (m.getOrganizerId() != null) {
                userIds.add(m.getOrganizerId());
            }
        });
        parts.forEach(p -> userIds.add(p.getUserId()));

        Map<Long, String> userNames = userIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(SysUser::getId, SysUser::getName, (a, b) -> a));

        Set<Long> deptIds = meetings.stream().map(Meeting::getDeptId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> deptNames = deptIds.isEmpty() ? Collections.emptyMap()
                : deptMapper.selectBatchIds(deptIds).stream()
                        .collect(Collectors.toMap(SysDept::getId, SysDept::getName, (a, b) -> a));

        List<MeetingVO> result = new ArrayList<>();
        for (Meeting m : meetings) {
            MeetingVO vo = new MeetingVO();
            vo.setId(m.getId());
            vo.setTitle(m.getTitle());
            vo.setOrganizerId(m.getOrganizerId());
            vo.setOrganizerName(m.getOrganizerId() == null ? null : userNames.get(m.getOrganizerId()));
            vo.setDeptId(m.getDeptId());
            vo.setDeptName(m.getDeptId() == null ? null : deptNames.get(m.getDeptId()));
            vo.setStartTime(m.getStartTime());
            vo.setEndTime(m.getEndTime());
            vo.setLocation(m.getLocation());
            vo.setStatus(m.getStatus());
            vo.setTemplateType(normalizeTemplate(m.getTemplateType()));
            vo.setAudioName(m.getAudioName());
            vo.setAudioSize(m.getAudioSize());
            vo.setHasAudio(StringUtils.hasText(m.getAudioPath()));
            vo.setHasTranscript(StringUtils.hasText(m.getTranscript()));
            vo.setCreatedAt(m.getCreatedAt());

            List<MeetingParticipant> ps = partsByMeeting.getOrDefault(m.getId(), List.of());
            vo.setParticipantIds(ps.stream().map(MeetingParticipant::getUserId).toList());
            vo.setParticipantNames(ps.stream()
                    .map(p -> userNames.getOrDefault(p.getUserId(), "未知"))
                    .toList());
            result.add(vo);
        }
        return result;
    }
}
