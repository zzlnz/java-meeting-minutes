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
    private String batchTaskNo;
    /** 来源文件 JSON 数组，含成功/失败状态 */
    private String sourceFiles;
    /** 跨文件冲突 JSON 数组 */
    private String conflicts;
    /** 分块抽取缺口 JSON 数组：某几块失败时记录，其余照常生成 */
    private String gaps;
    private Long createdBy;
    private Long publishedBy;
    private LocalDateTime publishedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
