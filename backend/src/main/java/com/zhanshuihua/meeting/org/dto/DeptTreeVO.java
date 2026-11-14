package com.zhanshuihua.meeting.org.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 部门树节点：children 递归嵌套，前端直接渲染 el-tree。
 */
@Data
public class DeptTreeVO {

    private Long id;
    private Long parentId;
    private String name;
    private Long leaderId;
    private String leaderName;
    private Integer sortOrder;
    private List<DeptTreeVO> children = new ArrayList<>();
}
