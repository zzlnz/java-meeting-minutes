package com.zhanshuihua.meeting.meeting.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface MeetingMapper extends BaseMapper<Meeting> {

    /**
     * XML 动态查询：状态集合、部门集合、标题关键字、开始时间区间。
     * 使用 @Param 命名参数，SQL 在 resources/mapper/MeetingMapper.xml 中维护。
     */
    IPage<Meeting> searchMeetings(IPage<Meeting> page,
                                  @Param("statuses") List<String> statuses,
                                  @Param("deptIds") List<Long> deptIds,
                                  @Param("keyword") String keyword,
                                  @Param("startTime") LocalDateTime startTime,
                                  @Param("endTime") LocalDateTime endTime,
                                  @Param("orderBy") String orderBy);
}
