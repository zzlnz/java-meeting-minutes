package com.zhanshuihua.meeting.minutes.export;

import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.minutes.dto.MinutesExportVO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * 纪要导出 PDF。
 *
 * 做成无状态的「POJO 进、byte[] 出」，和 Word 渲染器同一份数据、同一套测试思路。
 *
 * 中文字体是 PDF 的硬约束：PDFBox 必须显式嵌入一个含中文字形的 TTF，项目里没有自带字体，
 * 所以按「配置项优先 + 常见系统字体兜底」解析。都找不到就抛明确错误，
 * 而不是悄悄输出一份全是问号的文件。
 */
@Component
public class PdfMinutesWriter {

    private static final float MARGIN = 50f;
    private static final float TITLE_SIZE = 18f;
    private static final float SECTION_SIZE = 13f;
    private static final float BODY_SIZE = 11f;
    private static final float SMALL_SIZE = 9f;

    /** 常见系统自带的含中文字形的 TTF；.ttc 字体集合 PDFBox 无法直接加载，所以不列 */
    private static final List<String> FONT_CANDIDATES = List.of(
            "C:/Windows/Fonts/simhei.ttf",
            "C:/Windows/Fonts/Deng.ttf",
            "C:/Windows/Fonts/simkai.ttf",
            "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttf",
            "/System/Library/Fonts/STHeiti Light.ttc",
            "/System/Library/Fonts/Supplemental/Arial Unicode.ttf",
            "/Library/Fonts/Arial Unicode.ttf");

    @Value("${minutes.export.pdf-font:}")
    private String configuredFont;

    public byte[] write(MinutesExportVO vo) {
        try (PDDocument doc = new PDDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            PDType0Font font = loadFont(doc);
            Cursor cursor = new Cursor(doc, font);

            cursor.title(vo.getTitle());
            cursor.meta(vo);

            cursor.section("摘要");
            cursor.body(orDash(vo.getSummary()));

            if (!vo.getTopics().isEmpty()) {
                cursor.section("议题与结论");
                for (MinutesExportVO.TopicItem topic : vo.getTopics()) {
                    cursor.bullet(topic.getTitle() == null || topic.getTitle().isBlank()
                            ? orDash(topic.getConclusion())
                            : topic.getTitle() + "：" + orDash(topic.getConclusion()));
                }
            }

            if (!vo.getDecisions().isEmpty()) {
                cursor.section("决策点与依据");
                for (MinutesExportVO.DecisionItem decision : vo.getDecisions()) {
                    cursor.bullet(decision.getContent());
                    if (notBlank(decision.getQuote())) {
                        cursor.small("依据：" + decision.getQuote());
                    }
                }
            }

            if (!vo.getTodos().isEmpty()) {
                cursor.section("待办事项");
                for (MinutesExportVO.TodoItem todo : vo.getTodos()) {
                    cursor.bullet(todo.getContent());
                    cursor.small(todoLine(todo));
                    if (notBlank(todo.getQuote())) {
                        cursor.small("依据：" + todo.getQuote());
                    }
                }
            }

            if (!vo.getGaps().isEmpty()) {
                cursor.section("未处理到的片段");
                for (String gap : vo.getGaps()) {
                    cursor.bullet(gap);
                }
            }

            cursor.close();
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("生成 PDF 失败：" + e.getMessage(), e);
        }
    }

    private PDType0Font loadFont(PDDocument doc) throws IOException {
        List<String> candidates = new ArrayList<>();
        if (notBlank(configuredFont)) {
            candidates.add(configuredFont.trim());
        }
        candidates.addAll(FONT_CANDIDATES);

        for (String candidate : candidates) {
            Path path = Paths.get(candidate);
            if (!Files.isRegularFile(path)) {
                continue;
            }
            try (InputStream in = Files.newInputStream(path)) {
                return PDType0Font.load(doc, in, true);
            } catch (IOException | IllegalArgumentException e) {
                // 字体文件存在但 PDFBox 加载不了（例如 .ttc 集合），继续试下一个
            }
        }
        throw new BizException("找不到可用的中文字体，PDF 导出会输出乱码。"
                + "请把 minutes.export.pdf-font 指向一个含中文字形的 .ttf 文件");
    }

    private String todoLine(MinutesExportVO.TodoItem todo) {
        StringBuilder line = new StringBuilder();
        line.append("负责人：").append(orDash(todo.getAssigneeName()));
        line.append("　截止：").append(orDash(todo.getDueTime()));
        line.append("　优先级：").append(orDash(todo.getPriority()));
        if (notBlank(todo.getDispatchLabel())) {
            line.append("　").append(todo.getDispatchLabel());
        }
        return line.toString();
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static String orDash(String value) {
        return notBlank(value) ? value : "—";
    }

    /** 负责翻页和换行；每行一个文本对象，行宽按字体实际宽度切分 */
    private static final class Cursor {

        private final PDDocument doc;
        private final PDType0Font font;
        private PDPageContentStream stream;
        private float y;

        private Cursor(PDDocument doc, PDType0Font font) throws IOException {
            this.doc = doc;
            this.font = font;
            newPage();
        }

        private void newPage() throws IOException {
            if (stream != null) {
                stream.close();
            }
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            stream = new PDPageContentStream(doc, page);
            y = page.getMediaBox().getHeight() - MARGIN;
        }

        private void title(String text) throws IOException {
            line(orDash(text), TITLE_SIZE, MARGIN);
        }

        private void section(String text) throws IOException {
            y -= 8f;
            line(text, SECTION_SIZE, MARGIN);
        }

        private void body(String text) throws IOException {
            line(text, BODY_SIZE, MARGIN);
        }

        private void bullet(String text) throws IOException {
            line("· " + orDash(text), BODY_SIZE, MARGIN + 10f);
        }

        private void small(String text) throws IOException {
            line(text, SMALL_SIZE, MARGIN + 20f);
        }

        private void meta(MinutesExportVO vo) throws IOException {
            List<String> lines = new ArrayList<>();
            addIfPresent(lines, "会议类型", vo.getTemplateLabel());
            addIfPresent(lines, "部门", vo.getDeptName());
            addIfPresent(lines, "发起人", vo.getOrganizerName());
            addIfPresent(lines, "参会人", vo.getParticipantNames());
            addIfPresent(lines, "时间", vo.getStartTime());
            addIfPresent(lines, "地点", vo.getLocation());
            addIfPresent(lines, "纪要来源", vo.getSource());
            addIfPresent(lines, "状态", vo.getConfirmStatus());
            for (String line : lines) {
                small(line);
            }
        }

        private void addIfPresent(List<String> lines, String label, String value) {
            if (value != null && !value.isBlank()) {
                lines.add(label + "：" + value);
            }
        }

        private void line(String text, float size, float x) throws IOException {
            float lineHeight = size * 1.5f;
            float usableWidth = PDRectangle.A4.getWidth() - x - MARGIN;
            for (String piece : wrap(text, size, usableWidth)) {
                if (y - lineHeight < MARGIN) {
                    newPage();
                }
                y -= lineHeight;
                stream.beginText();
                stream.setFont(font, size);
                stream.newLineAtOffset(x, y);
                stream.showText(sanitize(piece));
                stream.endText();
            }
        }

        private List<String> wrap(String text, float size, float maxWidth) throws IOException {
            List<String> pieces = new ArrayList<>();
            if (text == null || text.isEmpty()) {
                pieces.add("");
                return pieces;
            }
            StringBuilder current = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '\n') {
                    pieces.add(current.toString());
                    current.setLength(0);
                    continue;
                }
                current.append(c);
                if (font.getStringWidth(current.toString()) / 1000f * size > maxWidth) {
                    current.setLength(current.length() - 1);
                    pieces.add(current.toString());
                    current.setLength(0);
                    current.append(c);
                }
            }
            if (current.length() > 0) {
                pieces.add(current.toString());
            }
            return pieces;
        }

        /** 字体里没有的字形会让 showText 抛异常，逐字探测后替换成 ?，避免整行丢失 */
        private String sanitize(String text) {
            StringBuilder safe = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                String ch = String.valueOf(text.charAt(i));
                try {
                    font.encode(ch);
                    safe.append(ch);
                } catch (IOException | IllegalArgumentException e) {
                    safe.append('?');
                }
            }
            return safe.toString();
        }

        private void close() throws IOException {
            if (stream != null) {
                stream.close();
                stream = null;
            }
        }
    }
}
