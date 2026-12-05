package com.zhanshuihua.meeting.common;

import lombok.Data;

import java.util.List;

/**
 * 分页返回体：只暴露前端需要的四个字段，不把 MyBatis-Plus 的 Page 对象整个吐出去。
 */
@Data
public class PageResult<T> {

    private long total;
    private long page;
    private long size;
    private List<T> records;

    public static <T> PageResult<T> of(long total, long page, long size, List<T> records) {
        PageResult<T> result = new PageResult<>();
        result.setTotal(total);
        result.setPage(page);
        result.setSize(size);
        result.setRecords(records);
        return result;
    }
}
