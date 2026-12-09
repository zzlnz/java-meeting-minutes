package com.zhanshuihua.meeting.ai.controller;

import com.zhanshuihua.meeting.ai.dto.AiTaskVO;
import com.zhanshuihua.meeting.ai.service.AiTaskService;
import com.zhanshuihua.meeting.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/ai/task")
@RequiredArgsConstructor
public class AiTaskController {

    private final AiTaskService aiTaskService;

    @PostMapping
    public Result<AiTaskVO> create(@RequestParam Long meetingId,
                                   @RequestParam Long operatorId) {
        return Result.ok(aiTaskService.create(meetingId, operatorId));
    }

    @GetMapping("/latest")
    public Result<AiTaskVO> latest(@RequestParam Long meetingId) {
        return Result.ok(aiTaskService.latest(meetingId));
    }

    /** 所有执行中的任务，供前端任务中心在任意页面恢复进度 */
    @GetMapping("/running")
    public Result<List<AiTaskVO>> running() {
        return Result.ok(aiTaskService.running());
    }

    @GetMapping("/{taskNo}")
    public Result<AiTaskVO> get(@PathVariable String taskNo) {
        return Result.ok(aiTaskService.get(taskNo));
    }

    @PostMapping("/{taskNo}/retry")
    public Result<AiTaskVO> retry(@PathVariable String taskNo,
                                  @RequestParam Long operatorId) {
        return Result.ok(aiTaskService.retry(taskNo, operatorId));
    }

    @PostMapping("/{taskNo}/cancel")
    public Result<AiTaskVO> cancel(@PathVariable String taskNo,
                                   @RequestParam Long operatorId) {
        return Result.ok(aiTaskService.cancel(taskNo, operatorId));
    }
}
