package com.zhanshuihua.meeting.minutes.controller;

import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.minutes.dto.MinutesExportVO;
import com.zhanshuihua.meeting.minutes.export.DocxMinutesWriter;
import com.zhanshuihua.meeting.minutes.export.PdfMinutesWriter;
import com.zhanshuihua.meeting.minutes.service.MinutesExportService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 纪要导出接口。
 *
 * 用 GET 是因为浏览器下载语义最自然（前端直接 window.location 即可）。
 * 注意 LoginInterceptor 只拦写方法，所以 GET 导出和系统里其他 GET 一样没有身份校验。
 */
@Controller
@RequestMapping("/api/minutes")
@RequiredArgsConstructor
public class MinutesExportController {

    private final MinutesExportService exportService;
    private final DocxMinutesWriter docxWriter;
    private final PdfMinutesWriter pdfWriter;

    @GetMapping("/{id}/export")
    public void export(@PathVariable Long id,
                       @RequestParam(defaultValue = "docx") String format,
                       HttpServletResponse response) throws IOException {
        String normalized = format == null ? "docx" : format.trim().toLowerCase();
        if (!"docx".equals(normalized) && !"pdf".equals(normalized)) {
            throw new BizException(400, "不支持的导出格式：" + format);
        }

        MinutesExportVO vo = exportService.build(id);
        // 先在内存里把字节全部生成完再写响应：边渲染边写的话，
        // 中途异常会被全局异常处理器渲染成 JSON 混进二进制流，文件就打不开了
        byte[] bytes = "pdf".equals(normalized) ? pdfWriter.write(vo) : docxWriter.write(vo);

        String fileName = safeName(vo.getTitle()) + "." + normalized;
        response.setContentType("pdf".equals(normalized)
                ? "application/pdf"
                : "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        response.setContentLength(bytes.length);
        // RFC 5987 编码，否则中文文件名在浏览器端乱码
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename*=UTF-8''" + URLEncoder.encode(fileName, StandardCharsets.UTF_8));
        response.getOutputStream().write(bytes);
        response.getOutputStream().flush();
    }

    private String safeName(String title) {
        if (title == null || title.isBlank()) {
            return "会议纪要";
        }
        return title.replaceAll("[\\\\/:*?\"<>|]", "_");
    }
}
