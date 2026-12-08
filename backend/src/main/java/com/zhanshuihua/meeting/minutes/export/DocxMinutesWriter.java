package com.zhanshuihua.meeting.minutes.export;

import com.zhanshuihua.meeting.minutes.dto.MinutesExportVO;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * 纪要导出 Word。
 *
 * 做成无状态的「POJO 进、byte[] 出」：不碰数据库、不起 Spring 上下文，
 * 所以单测只要塞 fixture 就能断言排版有没有丢。
 *
 * 字体由 Word 渲染，所以这里没有 PDF 那边的中文字体问题。
 */
@Component
public class DocxMinutesWriter {

    private static final String FONT = "微软雅黑";

    public byte[] write(MinutesExportVO vo) {
        try (XWPFDocument doc = new XWPFDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            title(doc, vo.getTitle());
            meta(doc, vo);

            section(doc, "摘要");
            body(doc, orDash(vo.getSummary()));

            if (!vo.getTopics().isEmpty()) {
                section(doc, "议题与结论");
                for (MinutesExportVO.TopicItem topic : vo.getTopics()) {
                    bullet(doc, boldPrefix(topic.getTitle(), topic.getConclusion()));
                }
            }

            if (!vo.getDecisions().isEmpty()) {
                section(doc, "决策点与依据");
                for (MinutesExportVO.DecisionItem decision : vo.getDecisions()) {
                    bullet(doc, decision.getContent());
                    if (notBlank(decision.getQuote())) {
                        small(doc, "依据：" + decision.getQuote());
                    }
                }
            }

            if (!vo.getTodos().isEmpty()) {
                section(doc, "待办事项");
                for (MinutesExportVO.TodoItem todo : vo.getTodos()) {
                    bullet(doc, todo.getContent());
                    small(doc, todoLine(todo));
                    if (notBlank(todo.getQuote())) {
                        small(doc, "依据：" + todo.getQuote());
                    }
                }
            }

            if (!vo.getGaps().isEmpty()) {
                section(doc, "未处理到的片段");
                for (String gap : vo.getGaps()) {
                    bullet(doc, gap);
                }
            }

            doc.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("生成 Word 失败：" + e.getMessage(), e);
        }
    }

    private void title(XWPFDocument doc, String text) {
        XWPFParagraph paragraph = doc.createParagraph();
        paragraph.setAlignment(ParagraphAlignment.CENTER);
        XWPFRun run = paragraph.createRun();
        run.setText(orDash(text));
        run.setBold(true);
        run.setFontSize(18);
        run.setFontFamily(FONT);
    }

    private void meta(XWPFDocument doc, MinutesExportVO vo) {
        List<String> lines = new java.util.ArrayList<>();
        addIfPresent(lines, "会议类型", vo.getTemplateLabel());
        addIfPresent(lines, "部门", vo.getDeptName());
        addIfPresent(lines, "发起人", vo.getOrganizerName());
        addIfPresent(lines, "参会人", vo.getParticipantNames());
        addIfPresent(lines, "时间", vo.getStartTime());
        addIfPresent(lines, "地点", vo.getLocation());
        addIfPresent(lines, "纪要来源", vo.getSource());
        addIfPresent(lines, "状态", vo.getConfirmStatus());
        for (String line : lines) {
            small(doc, line);
        }
    }

    private void section(XWPFDocument doc, String text) {
        XWPFParagraph paragraph = doc.createParagraph();
        XWPFRun run = paragraph.createRun();
        run.setText(text);
        run.setBold(true);
        run.setFontSize(13);
        run.setFontFamily(FONT);
    }

    private void body(XWPFDocument doc, String text) {
        XWPFParagraph paragraph = doc.createParagraph();
        XWPFRun run = paragraph.createRun();
        run.setText(text);
        run.setFontSize(11);
        run.setFontFamily(FONT);
    }

    private void bullet(XWPFDocument doc, String text) {
        body(doc, "· " + text);
    }

    private void small(XWPFDocument doc, String text) {
        XWPFParagraph paragraph = doc.createParagraph();
        XWPFRun run = paragraph.createRun();
        run.setText(text);
        run.setFontSize(9);
        run.setFontFamily(FONT);
    }

    private void addIfPresent(List<String> lines, String label, String value) {
        if (notBlank(value)) {
            lines.add(label + "：" + value);
        }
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

    private String boldPrefix(String head, String tail) {
        if (!notBlank(head)) {
            return orDash(tail);
        }
        return head + "：" + orDash(tail);
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private String orDash(String value) {
        return notBlank(value) ? value : "—";
    }
}
