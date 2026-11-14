package com.zhanshuihua.meeting.org.dto;

import lombok.Data;

/**
 * 员工列表展示对象：带上部门名，前端不用二次查询。
 */
@Data
public class UserVO {

    private Long id;
    private Long deptId;
    private String deptName;
    private String name;
    private String account;
    private String role;
    private String email;
    private Integer status;
}
