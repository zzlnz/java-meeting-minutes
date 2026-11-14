package com.zhanshuihua.meeting.file.dto;

import lombok.Data;

import java.util.List;

@Data
public class FileForm {

    /** 最多 5 个，每个不超过 20 字 */
    private List<String> tags;
    /** AUDIO / TEXT，为空表示不修改 */
    private String category;
}
