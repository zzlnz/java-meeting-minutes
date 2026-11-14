package com.zhanshuihua.meeting.org.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 新增/修改员工的入参。password 为空时默认 123456。
 */
@Data
public class UserForm {

    private Long deptId;

    @NotBlank(message = "姓名不能为空")
    private String name;

    @NotBlank(message = "账号不能为空")
    private String account;

    private String password;
    private String role;
    private String email;
    private Integer status;
}
