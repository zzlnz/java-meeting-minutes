package com.zhanshuihua.meeting.file.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class BatchParseForm {

    @NotEmpty(message = "请至少选择一个文件")
    @Size(max = 10, message = "单批次最多选择 10 个文件")
    private List<Long> fileIds;
}
