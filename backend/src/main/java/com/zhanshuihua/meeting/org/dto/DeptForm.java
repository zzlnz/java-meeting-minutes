package com.zhanshuihua.meeting.org.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class DeptForm {

    private Long parentId;

    @NotBlank(message = "部门名称不能为空")
    private String name;

    private Long leaderId;
    private Integer sortOrder;
    private Integer status;
}
