package com.zhanshuihua.meeting.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ai_call_log")
public class AiCallLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long taskId;
    private String stage;
    private String model;
    private String prompt;
    private String response;
    private Integer latencyMs;
    private Integer tokenIn;
    private Integer tokenOut;
    private Integer success;
    private LocalDateTime createdAt;
}
