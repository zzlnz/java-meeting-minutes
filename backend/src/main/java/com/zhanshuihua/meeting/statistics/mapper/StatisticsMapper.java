package com.zhanshuihua.meeting.statistics.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public interface StatisticsMapper {

    /**
     * 注解式动态 SQL：按会议状态统计数量，可按开始日期区间和状态过滤。
     * 这是 MyBatis 原生 @Select 能力，与 XML Mapper 并存。
     */
    @Select("""
            <script>
            SELECT status, COUNT(*) AS count
            FROM meeting
            <where>
                <if test="startDate != null">
                    AND start_time &gt;= #{startDate}
                </if>
                <if test="endDate != null">
                    AND start_time &lt; DATE_ADD(#{endDate}, INTERVAL 1 DAY)
                </if>
                <if test="status != null and status != ''">
                    AND status = #{status}
                </if>
            </where>
            GROUP BY status
            ORDER BY status
            </script>
            """)
    List<Map<String, Object>> countByStatus(@Param("startDate") LocalDate startDate,
                                            @Param("endDate") LocalDate endDate,
                                            @Param("status") String status);
}
