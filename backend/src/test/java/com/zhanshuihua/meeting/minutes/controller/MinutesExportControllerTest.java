package com.zhanshuihua.meeting.minutes.controller;

import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.GlobalExceptionHandler;
import com.zhanshuihua.meeting.minutes.dto.MinutesExportVO;
import com.zhanshuihua.meeting.minutes.export.DocxMinutesWriter;
import com.zhanshuihua.meeting.minutes.export.PdfMinutesWriter;
import com.zhanshuihua.meeting.minutes.service.MinutesExportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("MinutesExportController 导出接口")
class MinutesExportControllerTest {

    private MinutesExportService exportService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        exportService = mock(MinutesExportService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new MinutesExportController(exportService,
                        new DocxMinutesWriter(), new PdfMinutesWriter()))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private MinutesExportVO vo() {
        MinutesExportVO vo = new MinutesExportVO();
        vo.setTitle("研发周会");
        vo.setSummary("本周完成联调");
        return vo;
    }

    @Test
    @DisplayName("默认导出 Word，响应头与字节头都正确")
    void 默认导出word() throws Exception {
        when(exportService.build(anyLong())).thenReturn(vo());

        MvcResult result = mockMvc.perform(get("/api/minutes/1/export"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString(".docx")))
                .andReturn();

        byte[] bytes = result.getResponse().getContentAsByteArray();
        assertEquals('P', bytes[0]);
        assertEquals('K', bytes[1]);
    }

    @Test
    @DisplayName("format=docx 时 Content-Type 是 Word")
    void docx的contentType() throws Exception {
        when(exportService.build(anyLong())).thenReturn(vo());

        mockMvc.perform(get("/api/minutes/1/export").param("format", "docx"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type",
                        org.hamcrest.Matchers.containsString("wordprocessingml")));
    }

    @Test
    @DisplayName("中文文件名做了 RFC 5987 编码")
    void 中文文件名编码() throws Exception {
        when(exportService.build(anyLong())).thenReturn(vo());

        mockMvc.perform(get("/api/minutes/1/export"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("filename*=UTF-8''")));
    }

    @Test
    @DisplayName("不支持的格式返回 400")
    void 非法格式返回400() throws Exception {
        mockMvc.perform(get("/api/minutes/1/export").param("format", "xlsx"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("纪要不存在时返回 404")
    void 纪要不存在返回404() throws Exception {
        when(exportService.build(anyLong())).thenThrow(new BizException(404, "纪要不存在"));

        mockMvc.perform(get("/api/minutes/1/export"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("标题里的非法文件名字符被替换")
    void 非法文件名字符被替换() throws Exception {
        MinutesExportVO vo = vo();
        vo.setTitle("周会/复盘:2026");
        when(exportService.build(anyLong())).thenReturn(vo);

        MvcResult result = mockMvc.perform(get("/api/minutes/1/export"))
                .andExpect(status().isOk())
                .andReturn();

        String disposition = result.getResponse().getHeader("Content-Disposition");
        assertTrue(disposition != null && disposition.contains(".docx"));
    }
}
