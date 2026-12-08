package com.zhanshuihua.meeting.file.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 上传前批量查重请求。
 */
@Data
public class UploadDuplicateCheckRequest {

    private List<FileCandidate> files = new ArrayList<>();

    @Data
    public static class FileCandidate {
        private String originalName;
        private Long fileSize;
        private String contentHash;
    }
}
