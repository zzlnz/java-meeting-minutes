package com.zhanshuihua.meeting.file.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会议文件：一场会议可以有多份录音或文字稿，解析状态独立跟踪。
 */
@Data
@TableName("meeting_file")
public class MeetingFile {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long meetingId;
    private String originalName;
    private String storedName;
    private String filePath;
    private Long fileSize;
    private String fileExt;
    /** AUDIO / TEXT */
    private String category;
    /** 逗号分隔，最多 5 个 */
    private String tags;
    /** UPLOADED / PARSING / SUCCESS / FAILED */
    private String parseStatus;
    private String taskNo;
    private String errorMsg;
    private Long uploadedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
