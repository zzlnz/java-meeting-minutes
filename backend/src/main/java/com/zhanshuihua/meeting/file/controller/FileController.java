package com.zhanshuihua.meeting.file.controller;

import com.zhanshuihua.meeting.ai.dto.AiTaskVO;
import com.zhanshuihua.meeting.common.PageResult;
import com.zhanshuihua.meeting.common.Result;
import com.zhanshuihua.meeting.file.dto.FileForm;
import com.zhanshuihua.meeting.file.dto.FileVO;
import com.zhanshuihua.meeting.file.service.FileService;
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

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/file")
@RequiredArgsConstructor
public class FileController {

    private final FileService fileService;

    @GetMapping("/page")
    public Result<PageResult<FileVO>> page(
            @RequestParam Long meetingId,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "50") long size,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) String keyword) {
        return Result.ok(fileService.page(page, size, meetingId, category, tag, keyword));
    }

    /** 支持一次选择多个文件；单文件上限由 spring.servlet.multipart 控制 */
    @PostMapping("/upload")
    public Result<Map<String, Object>> upload(@RequestParam Long meetingId,
                                              @RequestParam("files") MultipartFile[] files,
                                              @RequestParam(required = false, defaultValue = "1") Long uploadedBy) {
        List<Long> ids = fileService.upload(meetingId, files, uploadedBy);
        return Result.ok(Map.of("count", ids.size(), "ids", ids));
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id,
                               @RequestBody FileForm form,
                               @RequestParam(required = false, defaultValue = "1") Long operatorId) {
        fileService.update(id, form, operatorId);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id,
                               @RequestParam(required = false, defaultValue = "1") Long operatorId) {
        fileService.delete(id, operatorId);
        return Result.ok();
    }

    @PostMapping("/batch-delete")
    public Result<Map<String, Integer>> batchDelete(@RequestBody List<Long> ids,
                                                    @RequestParam(required = false, defaultValue = "1") Long operatorId) {
        return Result.ok(Map.of("count", fileService.batchDelete(ids, operatorId)));
    }

    /** 用该文件作为输入，创建一次 AI 解析任务 */
    @PostMapping("/{id}/parse")
    public Result<AiTaskVO> parse(@PathVariable Long id,
                                  @RequestParam(required = false, defaultValue = "1") Long operatorId) {
        return Result.ok(fileService.parse(id, operatorId));
    }
}
