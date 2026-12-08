package com.zhanshuihua.meeting.minutes.service;

import com.zhanshuihua.meeting.ai.dto.ChunkGap;
import com.zhanshuihua.meeting.ai.pipeline.NormalizedMinutes;
import com.zhanshuihua.meeting.common.AuditService;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import com.zhanshuihua.meeting.minutes.entity.MeetingMinutes;
import com.zhanshuihua.meeting.minutes.mapper.MeetingMinutesMapper;
import com.zhanshuihua.meeting.notify.service.NotifyService;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import com.zhanshuihua.meeting.todo.service.TodoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("MinutesService 分块缺口落库")
class MinutesGapsTest {

    private MeetingMinutesMapper minutesMapper;
    private MinutesService service;

    @BeforeEach
    void setUp() {
        minutesMapper = mock(MeetingMinutesMapper.class);
        service = new MinutesService(minutesMapper, mock(MeetingService.class),
                mock(NotifyService.class), mock(AuditService.class), mock(SysUserMapper.class),
                mock(TodoService.class));
        // saveAiDraft 会先查当前最大版本号
        when(minutesMapper.selectList(any())).thenReturn(List.of());
    }

    private MeetingMinutes capture() {
        ArgumentCaptor<MeetingMinutes> captor = ArgumentCaptor.forClass(MeetingMinutes.class);
        verify(minutesMapper).insert(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("有缺口时序列化成 JSON 落库")
    void 有缺口时落库() {
        service.saveAiDraft(1L, new NormalizedMinutes(), 9L, null, null, null,
                List.of(new ChunkGap(2, 4, "模型超时")));

        String gaps = capture().getGaps();
        assertTrue(gaps.contains("\"chunkIndex\":2"), "应记录第几块: " + gaps);
        assertTrue(gaps.contains("\"total\":4"), "应记录总块数: " + gaps);
        assertTrue(gaps.contains("模型超时"), "应记录失败原因: " + gaps);
    }

    @Test
    @DisplayName("多块失败时全部记录")
    void 多块失败时全部记录() {
        service.saveAiDraft(1L, new NormalizedMinutes(), 9L, null, null, null,
                List.of(new ChunkGap(1, 3, "解析失败"), new ChunkGap(3, 3, "超时")));

        String gaps = capture().getGaps();
        assertTrue(gaps.contains("\"chunkIndex\":1"), gaps);
        assertTrue(gaps.contains("\"chunkIndex\":3"), gaps);
    }

    @Test
    @DisplayName("没有缺口时不写 gaps 列")
    void 没有缺口时不写() {
        service.saveAiDraft(1L, new NormalizedMinutes(), 9L, null, null, null, null);

        assertNull(capture().getGaps());
    }

    @Test
    @DisplayName("空缺口列表也不写 gaps 列")
    void 空缺口列表不写() {
        service.saveAiDraft(1L, new NormalizedMinutes(), 9L, null, null, null, List.of());

        assertNull(capture().getGaps());
    }

    @Test
    @DisplayName("缺口不影响纪要其余字段落库")
    void 缺口不影响其余字段() {
        NormalizedMinutes normalized = new NormalizedMinutes();
        normalized.setSummary("会议摘要");

        service.saveAiDraft(7L, normalized, 9L, null, null, null,
                List.of(new ChunkGap(1, 2, "超时")));

        MeetingMinutes minutes = capture();
        assertTrue("AI".equals(minutes.getSource()));
        assertTrue("DRAFT".equals(minutes.getConfirmStatus()), "AI 只产草稿");
        assertTrue("会议摘要".equals(minutes.getSummary()));
    }
}
