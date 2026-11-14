package com.zhanshuihua.meeting.todo.controller;

import com.zhanshuihua.meeting.common.PageResult;
import com.zhanshuihua.meeting.common.Result;
import com.zhanshuihua.meeting.todo.dto.TodoDispatchForm;
import com.zhanshuihua.meeting.todo.dto.TodoForm;
import com.zhanshuihua.meeting.todo.dto.TodoVO;
import com.zhanshuihua.meeting.todo.service.TodoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/todo")
@RequiredArgsConstructor
public class TodoController {

    private final TodoService todoService;

    @GetMapping("/page")
    public Result<PageResult<TodoVO>> page(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) Long assigneeId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String dispatchStatus,
            @RequestParam(required = false) Long meetingId,
            @RequestParam(required = false) Long creatorId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long viewerId) {
        return Result.ok(todoService.page(page, size, assigneeId, status, dispatchStatus, meetingId, creatorId, keyword, viewerId));
    }

    @GetMapping("/summary")
    public Result<Map<String, Long>> summary(@RequestParam(required = false) Long userId) {
        return Result.ok(todoService.summary(userId));
    }

    @GetMapping("/{id}")
    public Result<TodoVO> detail(@PathVariable Long id) {
        return Result.ok(todoService.detail(id));
    }

    @PostMapping
    public Result<Long> create(@RequestBody @Valid TodoForm form,
                               @RequestParam(required = false, defaultValue = "1") Long creatorId) {
        return Result.ok(todoService.create(form, creatorId));
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody @Valid TodoForm form,
                               @RequestParam(required = false) Long operatorId) {
        todoService.update(id, form, operatorId);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id,
                               @RequestParam(required = false) Long operatorId) {
        todoService.delete(id, operatorId);
        return Result.ok();
    }

    @PostMapping("/{id}/dispatch")
    public Result<Void> dispatch(@PathVariable Long id,
                                 @RequestBody TodoDispatchForm form,
                                 @RequestParam(required = false, defaultValue = "1") Long operatorId) {
        todoService.dispatch(id, form, operatorId);
        return Result.ok();
    }

    @PostMapping("/{id}/reassign")
    public Result<Void> reassign(@PathVariable Long id,
                                 @RequestBody TodoDispatchForm form,
                                 @RequestParam(required = false, defaultValue = "1") Long operatorId) {
        todoService.reassign(id, form, operatorId);
        return Result.ok();
    }

    @PostMapping("/dispatch-batch")
    public Result<Map<String, Integer>> batchDispatch(@RequestBody List<TodoDispatchForm> forms,
                                                      @RequestParam(required = false, defaultValue = "1") Long operatorId) {
        return Result.ok(Map.of("count", todoService.batchDispatch(forms, operatorId)));
    }

    @PostMapping("/{id}/status")
    public Result<Void> changeStatus(@PathVariable Long id, @RequestParam String status,
                                     @RequestParam(required = false, defaultValue = "1") Long operatorId) {
        todoService.changeStatus(id, status, operatorId);
        return Result.ok();
    }

    @PostMapping("/scan-overdue")
    public Result<Map<String, Integer>> scanOverdue() {
        return Result.ok(Map.of("count", todoService.scanOverdue()));
    }
}
