package com.zhanshuihua.meeting.file.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class FileForm {

    /** 最多 5 个，每个不超过 20 字 */
    @Size(max = 5, message = "标签最多 5 个")
    private List<@Size(max = 20, message = "单个标签不能超过 20 字") String> tags;
    /** AUDIO / TEXT，为空表示不修改 */
    @Size(max = 16, message = "分类长度不能超过 16")
    private String category;
}
