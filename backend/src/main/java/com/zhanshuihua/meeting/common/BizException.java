package com.zhanshuihua.meeting.common;

import lombok.Getter;

/**
 * 业务异常：code 直接用 HTTP 语义（400/401/403/404/409）。
 */
@Getter
public class BizException extends RuntimeException {

    private final int code;

    public BizException(String message) {
        this(400, message);
    }

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }
}
