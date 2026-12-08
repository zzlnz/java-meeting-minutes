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
    /** UPLOADED / QUEUED / TRANSCRIBING / EXTRACTING / SUCCESS / FAILED */
    private String parseStatus;
    private String taskNo;
    private String errorMsg;
    /** 该文件的转写/正文，预览和批量生成使用，避免多文件互相覆盖 */
    private String content;
    /** ASR 分句时间戳 JSON，用于录音与文字联动 */
    private String transcriptSegments;
    /** ASR / MANUAL */
    private String contentSource;
    /** 实际执行转写的 ASR 模型 */
    private String asrModel;
    /** 文件内容指纹 SHA-256 */
    private String contentHash;
    private Long uploadedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
