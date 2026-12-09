package com.zhanshuihua.meeting.ai.pipeline;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("AssigneeResolver 人名对齐")
class AssigneeResolverTest {

    private final AssigneeResolver resolver = new AssigneeResolver();
    private final List<UserRef> whitelist = List.of(new UserRef(1L, "张三"), new UserRef(2L, "李四"));

    @Test
    @DisplayName("姓名在依据句中出现时直接采信")
    void resolveNameInQuote() {
        var r = resolver.resolve("张三", "张三负责整理纪要", whitelist, "张三负责整理纪要");

        assertEquals(1L, r.userId());
        assertEquals("张三", r.name());
        assertFalse(r.needReview());
    }

    @Test
    @DisplayName("姓名只在全文出现时标记复核")
    void resolveNameOnlyInTranscriptNeedsReview() {
        var r = resolver.resolve("李四", "会后同步一下", whitelist, "李四说会后同步一下");

        assertEquals(2L, r.userId());
        assertTrue(r.needReview());
    }

    @Test
    @DisplayName("不在白名单的姓名返回空负责人")
    void resolveNameOutsideWhitelist() {
        var r = resolver.resolve("王五", "王五负责", whitelist, "王五负责");

        assertNull(r.userId());
        assertTrue(r.needReview());
    }

    @Test
    @DisplayName("姓名在白名单但原文未出现判定为臆造")
    void resolveFabricatedName() {
        var r = resolver.resolve("张三", "我来跟进", whitelist, "会议记录里没有这个名字");

        assertNull(r.userId());
        assertTrue(r.needReview());
    }

    @Test
    @DisplayName("模型未给姓名时按上下文点名兜底")
    void resolveByContext() {
        var r = resolver.resolve("我", "把会议纪要整理一下", whitelist, "张三，把会议纪要整理一下");

        assertEquals(1L, r.userId());
        assertFalse(r.needReview());
    }

    @Test
    @DisplayName("姓名后缀（经理）会被清洗")
    void resolveNameWithSuffix() {
        var r = resolver.resolve("张三经理", "张三跟进", whitelist, "张三跟进");

        assertEquals(1L, r.userId());
    }

    @Test
    @DisplayName("空白名单不臆造负责人")
    void resolveWithEmptyWhitelist() {
        var r = resolver.resolve("张三", "张三负责", List.of(), "张三负责");

        assertNull(r.userId());
        assertTrue(r.needReview());
    }

    @Test
    @DisplayName("英文会议中可通过账号拼音匹配白名单并验证原文点名")
    void resolveEnglishPinyinAssignee() {
        List<UserRef> refs = List.of(
                new UserRef(2L, "李四", "lisi"),
                new UserRef(3L, "刘洋", "liuyang")
        );

        var r1 = resolver.resolve("刘洋", "Liu Yang, please verify the portal links before Friday.",
                refs, "Liu Yang, please verify the portal links before Friday.");
        assertEquals(3L, r1.userId());
        assertEquals("刘洋", r1.name());
        assertFalse(r1.needReview());

        var r2 = resolver.resolve("Li Si", "Li Si will audit the old wiki pages.",
                refs, "Li Si will audit the old wiki pages.");
        assertEquals(2L, r2.userId());
        assertEquals("李四", r2.name());
        assertFalse(r2.needReview());
    }

    @Test
    @DisplayName("英文纯臆造人名仍会被拒绝置空")
    void rejectUnknownEnglishName() {
        List<UserRef> refs = List.of(new UserRef(3L, "刘洋", "liuyang"));
        var r = resolver.resolve("Michael", "Michael will prepare the deck.",
                refs, "Michael will prepare the deck.");

        assertNull(r.userId());
        assertTrue(r.needReview());
    }
}
