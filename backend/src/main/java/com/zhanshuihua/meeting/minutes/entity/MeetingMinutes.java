package com.zhanshuihua.meeting.minutes.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("meeting_minutes")
public class MeetingMinutes {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long meetingId;
    private Integer version;
    private String summary;
    private String topics;
    private String decisions;
    private String source;
    private String confirmStatus;
    private Long createdBy;
    private Long publishedBy;
    private LocalDateTime publishedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
