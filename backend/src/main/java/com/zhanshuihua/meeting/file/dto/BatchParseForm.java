package com.zhanshuihua.meeting.file.dto;

import lombok.Data;

import java.util.List;

@Data
public class BatchParseForm {

    private List<Long> fileIds;
}
