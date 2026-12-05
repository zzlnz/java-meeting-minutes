package com.zhanshuihua.meeting.common;

import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.InitBinder;

import java.beans.PropertyEditorSupport;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 全局数据绑定配置：
 * 1. 空字符串自动转 null，避免把 "" 当成有效参数；
 * 2. LocalDate 支持 yyyy-MM-dd 格式，配合 @DateTimeFormat 使用。
 */
@ControllerAdvice
public class GlobalBindingConfig {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.registerCustomEditor(String.class, new StringTrimmerEditor(true));
        binder.registerCustomEditor(LocalDate.class, new PropertyEditorSupport() {
            @Override
            public void setAsText(String text) {
                if (text == null || text.isBlank()) {
                    setValue(null);
                    return;
                }
                try {
                    setValue(LocalDate.parse(text, DATE_FORMATTER));
                } catch (Exception e) {
                    throw new BizException(400, "日期格式应为 yyyy-MM-dd");
                }
            }
        });
    }
}
