package com.zhanshuihua.meeting.meeting.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会议。audio_path 允许为空：没录音也能建会、手写纪要，这是业务底座的前提。
 */
@Data
@TableName("meeting")
public class Meeting {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String title;
    private Long organizerId;
    private Long deptId;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private String location;
    private String status;
    private String templateType;
    private String audioPath;
    private String audioName;
    private Long audioSize;
    private String transcript;
    private String transcriptSource;
    private String transcriptModel;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
