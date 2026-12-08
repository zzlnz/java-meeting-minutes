package com.zhanshuihua.meeting.meeting.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class MeetingVO {

    private Long id;
    private String title;
    private Long organizerId;
    private String organizerName;
    private Long deptId;
    private String deptName;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime startTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime endTime;

    private String location;
    private String status;
    private String templateType;
    private String audioName;
    private Long audioSize;
    private Boolean hasAudio;
    private Boolean hasTranscript;
    private String transcriptSource;
    private String transcriptModel;
    private List<Long> participantIds;
    private List<String> participantNames;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
}
