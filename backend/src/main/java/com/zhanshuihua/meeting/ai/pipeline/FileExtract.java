package com.zhanshuihua.meeting.ai.pipeline;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 单个文件的抽取结果，跨文件归并时的输入。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FileExtract {

    private Long fileId;
    private String fileName;
    private String category;
    private AiMinutesJson result;
}
