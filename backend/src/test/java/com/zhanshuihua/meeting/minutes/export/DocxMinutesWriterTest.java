package com.zhanshuihua.meeting.minutes.export;

import com.zhanshuihua.meeting.minutes.dto.MinutesExportVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("DocxMinutesWriter 导出 Word")
class DocxMinutesWriterTest {

    private final DocxMinutesWriter writer = new DocxMinutesWriter();

    private MinutesExportVO sample() {
        MinutesExportVO vo = new MinutesExportVO();
        vo.setTitle("研发周会");
        vo.setTemplateLabel("周会");
        vo.setDeptName("研发部");
        vo.setOrganizerName("张三");
        vo.setParticipantNames("张三、李四");
        vo.setStartTime("2026-12-08 15:00");
        vo.setSource("AI 生成");
        vo.setConfirmStatus("草稿待确认");
        vo.setSummary("本周完成了转写链路联调。");

        MinutesExportVO.TopicItem topic = new MinutesExportVO.TopicItem();
        topic.setTitle("转写链路");
        topic.setConclusion("已完成联调");
        vo.setTopics(List.of(topic));

        MinutesExportVO.DecisionItem decision = new MinutesExportVO.DecisionItem();
        decision.setContent("下周三上线");
        decision.setQuote("下周三上线");
        vo.setDecisions(List.of(decision));

        MinutesExportVO.TodoItem todo = new MinutesExportVO.TodoItem();
        todo.setContent("补测试用例");
        todo.setAssigneeName("王五");
        todo.setDueTime("2026-12-10 18:00");
        todo.setPriority("HIGH");
        todo.setDispatchLabel("草稿待确认");
        vo.setTodos(List.of(todo));

        vo.setGaps(List.of("第 2/4 段抽取失败：模型超时"));
        return vo;
    }

    /** docx 本质是 zip，解出 document.xml 才能断言中文标题和内容真的写进去了 */
    private String documentXml(byte[] docx) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(docx))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if ("word/document.xml".equals(entry.getName())) {
                    return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        return null;
    }

    @Test
    @DisplayName("产出的是合法 docx（ZIP 魔数）")
    void 产出合法docx() {
        byte[] bytes = writer.write(sample());

        assertTrue(bytes.length > 0);
        assertEquals('P', bytes[0]);
        assertEquals('K', bytes[1]);
        assertEquals(3, bytes[2]);
        assertEquals(4, bytes[3]);
    }

    @Test
    @DisplayName("标题与各章节中文标题都写进了文档")
    void 中文标题保留() throws Exception {
        String xml = documentXml(writer.write(sample()));

        assertNotNull(xml, "应包含 word/document.xml");
        assertTrue(xml.contains("研发周会"), "标题");
        assertTrue(xml.contains("摘要"), "摘要章节");
        assertTrue(xml.contains("议题与结论"), "议题章节");
        assertTrue(xml.contains("决策点与依据"), "决策章节");
        assertTrue(xml.contains("待办事项"), "待办章节");
        assertTrue(xml.contains("未处理到的片段"), "缺口章节");
    }

    @Test
    @DisplayName("正文内容与缺口说明都保留")
    void 正文内容保留() throws Exception {
        String xml = documentXml(writer.write(sample()));

        assertTrue(xml.contains("本周完成了转写链路联调"));
        assertTrue(xml.contains("已完成联调"));
        assertTrue(xml.contains("下周三上线"));
        assertTrue(xml.contains("补测试用例"));
        assertTrue(xml.contains("王五"));
        assertTrue(xml.contains("第 2/4 段抽取失败"));
    }

    @Test
    @DisplayName("空纪要也能导出，不抛异常")
    void 空纪要可导出() throws Exception {
        byte[] bytes = writer.write(new MinutesExportVO());

        assertTrue(bytes.length > 0);
        assertNotNull(documentXml(bytes));
    }

    @Test
    @DisplayName("没有缺口时不出现缺口章节")
    void 无缺口时不写缺口章节() throws Exception {
        MinutesExportVO vo = sample();
        vo.setGaps(List.of());

        String xml = documentXml(writer.write(vo));

        assertTrue(!xml.contains("未处理到的片段"));
    }
}
