package com.zhanshuihua.meeting.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.config.AiProperties;
import com.zhanshuihua.meeting.ai.entity.AiArtifact;
import com.zhanshuihua.meeting.ai.entity.AiCallLog;
import com.zhanshuihua.meeting.ai.llm.LlmClient;
import com.zhanshuihua.meeting.ai.mapper.AiArtifactMapper;
import com.zhanshuihua.meeting.ai.mapper.AiCallLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 中间产物 + 调用日志。答辩时能拿出“每一步输入输出是什么、花了多少 token”。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiTraceService {

    private final AiArtifactMapper artifactMapper;
    private final AiCallLogMapper callLogMapper;
    private final ObjectMapper objectMapper;
    private final AiProperties aiProperties;

    public void artifact(Long taskId, String stage, Object payload) {
        try {
            AiArtifact a = new AiArtifact();
            a.setTaskId(taskId);
            a.setStage(stage);
            a.setPayload(payload instanceof String s ? s : objectMapper.writeValueAsString(payload));
            artifactMapper.insert(a);
        } catch (Exception e) {
            log.warn("保存 AI 中间产物失败 stage={}", stage, e);
        }
    }

    public void call(Long taskId, String stage, String prompt, LlmClient.LlmResponse response) {
        try {
            AiCallLog l = new AiCallLog();
            l.setTaskId(taskId);
            l.setStage(stage);
            l.setModel(aiProperties.getLlm().getModel());
            l.setPrompt(prompt);
            l.setResponse(response.getContent());
            l.setLatencyMs((int) response.getLatencyMs());
            l.setTokenIn(response.getPromptTokens());
            l.setTokenOut(response.getOutputTokens());
            l.setSuccess(1);
            callLogMapper.insert(l);
        } catch (Exception e) {
            log.warn("保存 AI 调用日志失败 stage={}", stage, e);
        }
    }

    public void fail(Long taskId, String stage, String prompt, String errorMsg, long latencyMs) {
        try {
            AiCallLog l = new AiCallLog();
            l.setTaskId(taskId);
            l.setStage(stage);
            l.setModel(aiProperties.getLlm().getModel());
            l.setPrompt(prompt);
            l.setResponse(errorMsg);
            l.setLatencyMs((int) latencyMs);
            l.setSuccess(0);
            callLogMapper.insert(l);
        } catch (Exception e) {
            log.warn("保存 AI 失败日志失败 stage={}", stage, e);
        }
    }
}
