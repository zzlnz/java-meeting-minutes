package com.zhanshuihua.meeting.file.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量生成前的预检结果：文件数、大小、音频时长、预计耗时和不可用原因。
 */
@Data
public class BatchPrecheckVO {

    private Long meetingId;
    private int totalSelected;
    private int eligibleCount;
    private int unavailableCount;
    private long totalSize;
    private String totalSizeText;

    private int audioDurationSeconds;
    private String audioDurationText;
    private int pendingAudioCount;
    private boolean durationEstimated;

    private int estimatedMinSeconds;
    private int estimatedMaxSeconds;
    private String estimatedText;
    private int estimatedAsrSeconds;
    private int estimatedLlmSeconds;
    private String estimatedAsrText;
    private String estimatedLlmText;
    private String engineSummary;

    private boolean canStart;
    private boolean running;
    private String blockReason;
    private List<String> warnings = new ArrayList<>();
    private List<BatchFileVO> eligibleFiles = new ArrayList<>();
    private List<UnavailableFile> unavailableFiles = new ArrayList<>();

    @Data
    public static class BatchFileVO {
        private Long id;
        private String originalName;
        private String category;
        private Long fileSize;
        private String fileSizeText;
        private Integer durationSeconds;
        private String durationText;
        private String status;
    }

    @Data
    public static class UnavailableFile {
        private Long id;
        private String originalName;
        private String reason;
    }
}
