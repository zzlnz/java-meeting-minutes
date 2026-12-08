package com.zhanshuihua.meeting.file.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class FileVO {

    private Long id;
    private Long meetingId;
    private String originalName;
    private Long fileSize;
    private String fileSizeText;
    private String fileExt;
    /** AUDIO / TEXT */
    private String category;
    private String asrModel;
    private boolean hasContent;
    private List<String> tags;
    /** UPLOADED / PARSING / SUCCESS / FAILED */
    private String parseStatus;
    private String taskNo;
    private String errorMsg;
    private Long uploadedBy;
    private String uploadedByName;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
}
