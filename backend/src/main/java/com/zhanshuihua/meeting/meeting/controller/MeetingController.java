package com.zhanshuihua.meeting.meeting.controller;

import com.zhanshuihua.meeting.common.PageResult;
import com.zhanshuihua.meeting.common.Result;
import com.zhanshuihua.meeting.meeting.dto.MeetingForm;
import com.zhanshuihua.meeting.meeting.dto.MeetingVO;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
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
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/meeting")
@RequiredArgsConstructor
public class MeetingController {

    private final MeetingService meetingService;

    @GetMapping("/page")
    public Result<PageResult<MeetingVO>> page(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long deptId) {
        return Result.ok(meetingService.page(page, size, status, keyword, deptId));
    }

    @GetMapping("/{id}")
    public Result<MeetingVO> detail(@PathVariable Long id) {
        return Result.ok(meetingService.detail(id));
    }

    @PostMapping
    public Result<Long> create(@RequestBody @Valid MeetingForm form,
                               @RequestParam Long organizerId) {
        return Result.ok(meetingService.create(form, organizerId));
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody @Valid MeetingForm form,
                               @RequestParam Long userId) {
        meetingService.update(id, form, userId);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id,
                               @RequestParam Long operatorId) {
        meetingService.delete(id, operatorId);
        return Result.ok();
    }

    @PostMapping("/{id}/status")
    public Result<Void> changeStatus(@PathVariable Long id, @RequestParam String status,
                                     @RequestParam Long operatorId) {
        meetingService.changeStatus(id, status, operatorId);
        return Result.ok();
    }

    @PostMapping("/{id}/upload")
    public Result<Map<String, Object>> upload(@PathVariable Long id,
                                              @RequestParam("file") MultipartFile file,
                                              @RequestParam Long operatorId) {
        return Result.ok(meetingService.upload(id, file, operatorId));
    }

    @GetMapping("/{id}/transcript")
    public Result<Map<String, Object>> transcript(@PathVariable Long id) {
        return Result.ok(meetingService.transcript(id));
    }
}
