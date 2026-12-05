package com.zhanshuihua.meeting.meeting.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class MeetingForm {

    @NotBlank(message = "会议标题不能为空")
    private String title;

    private Long deptId;

    /** 会议发起人；前端创建时传当前登录人 */
    private Long organizerId;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @NotNull(message = "会议开始时间不能为空")
    private LocalDateTime startTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime endTime;

    private String location;

    /** GENERAL / REVIEW / WEEKLY / ONE_ON_ONE / RETRO */
    private String templateType;

    /** 参会人 id 列表，允许为空 */
    private List<Long> participantIds;
}
