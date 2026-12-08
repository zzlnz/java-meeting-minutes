package com.zhanshuihua.meeting.file.controller;

import com.zhanshuihua.meeting.ai.dto.AiTaskVO;
import com.zhanshuihua.meeting.common.PageResult;
import com.zhanshuihua.meeting.common.Result;
import com.zhanshuihua.meeting.file.dto.BatchParseForm;
import com.zhanshuihua.meeting.file.dto.BatchPrecheckVO;
import com.zhanshuihua.meeting.file.dto.FileForm;
import com.zhanshuihua.meeting.file.dto.FileVO;
import com.zhanshuihua.meeting.file.dto.UploadDuplicateCheckRequest;
import com.zhanshuihua.meeting.file.dto.UploadDuplicateCheckVO;
import com.zhanshuihua.meeting.file.service.FileService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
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

    /** 上传前查重：检测同名、同内容（跨会议/同会议）及批次内重复 */
    @PostMapping("/check-duplicate")
    public Result<UploadDuplicateCheckVO> checkDuplicate(
            @RequestParam Long meetingId,
            @RequestBody(required = false) UploadDuplicateCheckRequest request,
            @RequestParam Long operatorId) {
        List<UploadDuplicateCheckRequest.FileCandidate> files = request == null ? List.of() : request.getFiles();
        return Result.ok(fileService.checkDuplicates(meetingId, files, operatorId));
    }

    /** 支持一次选择多个文件；单文件上限由 spring.servlet.multipart 控制；支持 force=true 强制覆盖提醒上传 */
    @PostMapping("/upload")
    public Result<Map<String, Object>> upload(@RequestParam Long meetingId,
                                              @RequestParam("files") MultipartFile[] files,
                                              @RequestParam Long uploadedBy,
                                              @RequestParam(defaultValue = "false") boolean force) {
        List<Long> ids = fileService.upload(meetingId, files, uploadedBy, force);
        return Result.ok(Map.of("count", ids.size(), "ids", ids));
    }

    /** 批量生成前的预检：文件数、大小、时长、预计耗时和不可用原因 */
    @GetMapping("/batch-precheck")
    public Result<BatchPrecheckVO> batchPrecheck(
            @RequestParam Long meetingId,
            @RequestParam(required = false) List<Long> fileIds,
            @RequestParam Long operatorId) {
        return Result.ok(fileService.batchPrecheck(meetingId, fileIds, operatorId));
    }

    /** 创建批量生成任务：多个文件依次解析，最终归并成一份统一纪要草稿 */
    @PostMapping("/batch-parse")
    public Result<AiTaskVO> batchParse(
            @RequestParam Long meetingId,
            @RequestBody @Valid BatchParseForm form,
            @RequestParam Long operatorId) {
        return Result.ok(fileService.batchParse(meetingId, form.getFileIds(), operatorId));
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id,
                               @RequestBody @Valid FileForm form,
                               @RequestParam Long operatorId) {
        fileService.update(id, form, operatorId);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id,
                               @RequestParam Long operatorId) {
        fileService.delete(id, operatorId);
        return Result.ok();
    }

    @PostMapping("/batch-delete")
    public Result<Map<String, Integer>> batchDelete(@RequestBody List<Long> ids,
                                                    @RequestParam Long operatorId) {
        return Result.ok(Map.of("count", fileService.batchDelete(ids, operatorId)));
    }

    /** 音频在线播放，浏览器 audio 标签直接使用；支持 Range 以便拖动进度条 */
    @GetMapping("/{id}/preview")
    public void preview(
            @PathVariable Long id,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader,
            HttpServletResponse response) throws IOException {
        Path path = fileService.previewPath(id);
        long length = Files.size(path);
        String fileName = path.getFileName().toString().toLowerCase();
        MediaType mediaType;
        if (fileName.endsWith(".webm")) {
            mediaType = MediaType.parseMediaType("audio/webm");
        } else if (fileName.endsWith(".ogg")) {
            mediaType = MediaType.parseMediaType("audio/ogg");
        } else {
            mediaType = MediaTypeFactory.getMediaType(fileName)
                    .orElse(MediaType.APPLICATION_OCTET_STREAM);
        }
        response.setContentType(mediaType.toString());
        response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");

        long start = 0;
        long end = length - 1;
        if (StringUtils.hasText(rangeHeader)) {
            try {
                HttpRange range = HttpRange.parseRanges(rangeHeader).get(0);
                start = range.getRangeStart(length);
                end = range.getRangeEnd(length);
                response.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
                response.setHeader(HttpHeaders.CONTENT_RANGE,
                        "bytes " + start + "-" + end + "/" + length);
            } catch (IllegalArgumentException ignored) {
                // 非法 Range 头兜底返回完整文件
            }
        }
        long remaining = end - start + 1;
        response.setContentLengthLong(remaining);
        try (InputStream in = Files.newInputStream(path);
             OutputStream out = response.getOutputStream()) {
            in.skipNBytes(start);
            byte[] buffer = new byte[8192];
            while (remaining > 0) {
                int read = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (read < 0) {
                    break;
                }
                out.write(buffer, 0, read);
                remaining -= read;
            }
            out.flush();
        } catch (IOException e) {
            if (!response.isCommitted()) {
                throw e;
            }
            // 用户关闭预览或拖动进度条时浏览器会主动断开，响应已提交，无需再交给全局异常处理
        }
    }

    /** 文字稿预览：TEXT 返回文件内容，AUDIO 返回会议转写全文 */
    @GetMapping("/{id}/text")
    public Result<Map<String, Object>> text(@PathVariable Long id) {
        return Result.ok(fileService.text(id));
    }

    /** 用该文件作为输入，创建一次 AI 解析任务 */
    @PostMapping("/{id}/parse")
    public Result<AiTaskVO> parse(@PathVariable Long id,
                                  @RequestParam Long operatorId) {
        return Result.ok(fileService.parse(id, operatorId));
    }
}
