package com.zhanshuihua.meeting.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ai_artifact")
public class AiArtifact {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long taskId;
    private String stage;
    private String payload;
    private LocalDateTime createdAt;
}
