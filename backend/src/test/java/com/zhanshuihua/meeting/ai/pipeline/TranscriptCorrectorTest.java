package com.zhanshuihua.meeting.ai.pipeline;

import com.zhanshuihua.meeting.ai.config.AiProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@DisplayName("TranscriptCorrector 同音字纠错")
class TranscriptCorrectorTest {

    private static TranscriptCorrector corrector(Map<String, String> rules) {
        AiProperties props = new AiProperties();
        props.setCorrections(rules.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue())
                .toList());
        return new TranscriptCorrector(props);
    }

    @Test
    @DisplayName("实测已命中的两条仍然生效")
    void 实测命中项仍生效() {
        TranscriptCorrector c = corrector(Map.of(
                "连条", "联调",
                "测试用力", "测试用例"));

        assertEquals("联调", c.correct("连条"));
        assertEquals("测试用例", c.correct("测试用力"));
    }

    @Test
    @DisplayName("实测漏改的四条补齐后能纠正")
    void 实测漏改项补齐后生效() {
        TranscriptCorrector c = corrector(Map.of(
                "网五", "王五",
                "BOG", "BUG",
                "照明", "赵敏",
                "出出稿", "出初稿"));

        assertEquals("王五负责测试", c.correct("网五负责测试"));
        assertEquals("这个 BUG 要修", c.correct("这个 BOG 要修"));
        assertEquals("赵敏跟进", c.correct("照明跟进"));
        assertEquals("出初稿", c.correct("出出稿"));
    }

    @Test
    @DisplayName("长词优先于短词，避免短词先替换吃掉长词")
    void 长词优先于短词() {
        // 短词「点」若先替换，会把「买点」拆成「买X」
        TranscriptCorrector c = corrector(Map.of(
                "点", "X",
                "买点", "埋点"));

        assertEquals("埋点", c.correct("买点"));
    }

    @Test
    @DisplayName("同一句里多处错词全部替换")
    void 多处错词全部替换() {
        TranscriptCorrector c = corrector(Map.of(
                "连条", "联调",
                "测试用力", "测试用例"));

        assertEquals("联调通过后补测试用例", c.correct("连条通过后补测试用力"));
    }

    @Test
    @DisplayName("空值与空串原样返回")
    void 空值与空串原样返回() {
        TranscriptCorrector c = corrector(Map.of("连条", "联调"));

        assertNull(c.correct(null));
        assertEquals("", c.correct(""));
    }

    @Test
    @DisplayName("未配置词表时不改动文本")
    void 未配置词表时不改动文本() {
        TranscriptCorrector c = corrector(Map.of());

        assertEquals("连条通过", c.correct("连条通过"));
    }

    @Test
    @DisplayName("不产生级联替换：替换结果不会被下一条规则再改一次")
    void 不产生级联替换() {
        // 逐条 replace 会得到「接口联调」，单遍扫描只替换一次，得到「联调」
        TranscriptCorrector c = corrector(Map.of(
                "连条", "联调",
                "联调", "接口联调"));

        assertEquals("联调", c.correct("连条"));
    }

    @Test
    @DisplayName("不含错词的文本不被改动")
    void 正常文本不被改动() {
        TranscriptCorrector c = corrector(Map.of("连条", "联调"));

        assertEquals("前端联调已完成", c.correct("前端联调已完成"));
    }

    @Test
    @DisplayName("application.yml 里的 23 条词表能绑定并真正生效")
    void 词表从配置文件正确绑定并生效() throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        Binder binder = new Binder(ConfigurationPropertySources.from(sources));
        List<String> bound = binder.bind("ai.corrections", Bindable.listOf(String.class)).get();

        assertEquals(23, bound.size(), "实际绑定到: " + bound);

        AiProperties props = new AiProperties();
        props.setCorrections(bound);
        TranscriptCorrector c = new TranscriptCorrector(props);

        assertEquals("联调", c.correct("连条"));
        assertEquals("测试用例", c.correct("测试用力"));
        assertEquals("王五", c.correct("网五"));
        assertEquals("BUG", c.correct("BOG"));
        assertEquals("赵敏", c.correct("照明"));
        assertEquals("出初稿", c.correct("出出稿"));
    }
}
