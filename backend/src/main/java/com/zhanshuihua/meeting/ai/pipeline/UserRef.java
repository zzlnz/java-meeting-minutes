package com.zhanshuihua.meeting.ai.pipeline;

public record UserRef(Long id, String name, String account) {

    public UserRef(Long id, String name) {
        this(id, name, null);
    }
}
