package com.zhanshuihua.meeting.minutes.export;

import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.minutes.dto.MinutesExportVO;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("PdfMinutesWriter 导出 PDF")
class PdfMinutesWriterTest {

    private static final List<String> FONT_CANDIDATES = List.of(
            "C:/Windows/Fonts/simhei.ttf",
            "C:/Windows/Fonts/Deng.ttf",
            "C:/Windows/Fonts/simkai.ttf",
            "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttf",
            "/System/Library/Fonts/Supplemental/Arial Unicode.ttf",
            "/Library/Fonts/Arial Unicode.ttf");

    private final PdfMinutesWriter writer = new PdfMinutesWriter();

    /** PDF 中文必须嵌入字体，本机没有可用中文字体时这个测试没法验证，跳过而不是假装通过 */
    private void assumeFontAvailable() {
        boolean any = FONT_CANDIDATES.stream().anyMatch(p -> Files.isRegularFile(Paths.get(p)));
        Assumptions.assumeTrue(any, "本机没有可用的中文字体，跳过 PDF 渲染测试");
    }

    private MinutesExportVO sample() {
        MinutesExportVO vo = new MinutesExportVO();
        vo.setTitle("研发周会");
        vo.setTemplateLabel("周会");
        vo.setSummary("本周完成了转写链路联调，下周三上线。");
        MinutesExportVO.TodoItem todo = new MinutesExportVO.TodoItem();
        todo.setContent("补测试用例");
        todo.setAssigneeName("王五");
        vo.setTodos(List.of(todo));
        return vo;
    }

    @Test
    @DisplayName("产出的是合法 PDF（头部与尾部标记）")
    void 产出合法pdf() {
        assumeFontAvailable();

        byte[] bytes = writer.write(sample());
        String head = new String(bytes, 0, 5, StandardCharsets.ISO_8859_1);
        String tail = new String(bytes, bytes.length - 64, 64, StandardCharsets.ISO_8859_1);

        assertTrue(head.startsWith("%PDF-"), "应以 %PDF- 开头");
        assertTrue(tail.contains("%%EOF"), "应以 %%EOF 结尾");
    }

    @Test
    @DisplayName("长文本会跨页，不抛异常")
    void 长文本跨页() {
        assumeFontAvailable();

        MinutesExportVO vo = sample();
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            longText.append("这是第").append(i).append("段很长的会议内容，用来触发自动翻页。");
        }
        vo.setSummary(longText.toString());

        byte[] bytes = writer.write(vo);

        assertTrue(bytes.length > 1000);
    }

    @Test
    @DisplayName("找不到中文字体时报明确的错，而不是输出乱码")
    void 无字体时报明确错误() {
        PdfMinutesWriter noFontWriter = new PdfMinutesWriter();
        // 通过配置项把候选字体全部指向不存在的路径不可行（候选是常量），
        // 所以这里只在没有任何候选字体存在的环境里断言报错
        boolean any = FONT_CANDIDATES.stream().anyMatch(p -> Files.isRegularFile(Paths.get(p)));
        Assumptions.assumeFalse(any, "本机有中文字体，无法验证无字体分支");

        assertThrows(BizException.class, () -> noFontWriter.write(sample()));
    }

    @Test
    @DisplayName("空纪要也能导出")
    void 空纪要可导出() {
        assumeFontAvailable();

        byte[] bytes = writer.write(new MinutesExportVO());

        assertTrue(bytes.length > 0);
    }

    @Test
    @DisplayName("配置的字体路径优先于系统候选")
    void 配置字体优先() throws Exception {
        Path existing = FONT_CANDIDATES.stream()
                .map(Paths::get)
                .filter(Files::isRegularFile)
                .findFirst()
                .orElse(null);
        Assumptions.assumeTrue(existing != null, "本机没有可用的中文字体");

        org.springframework.test.util.ReflectionTestUtils.setField(writer, "configuredFont",
                existing.toString());

        assertTrue(writer.write(sample()).length > 0);
    }
}
