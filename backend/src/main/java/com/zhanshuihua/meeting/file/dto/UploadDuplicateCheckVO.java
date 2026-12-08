package com.zhanshuihua.meeting.file.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 上传前/上传时重复文件检测结果。
 */
@Data
public class UploadDuplicateCheckVO {

    private boolean hasDuplicates;
    private int totalChecked;
    private int duplicateCount;
    private List<DuplicateItem> duplicates = new ArrayList<>();

    @Data
    public static class DuplicateItem {
        private int index;
        private String fileName;
        private String category;
        /** SAME_CONTENT_IN_MEETING / SAME_NAME_IN_MEETING / SAME_CONTENT_OTHER_MEETING / DUPLICATE_IN_BATCH */
        private String matchType;
        private String reason;
        private Long existingFileId;
        private String existingFileName;
        private Long existingMeetingId;
        private String existingMeetingTitle;
        private String existingCreatedAt;
    }
}
