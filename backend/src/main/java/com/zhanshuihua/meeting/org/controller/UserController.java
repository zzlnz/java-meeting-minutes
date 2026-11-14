package com.zhanshuihua.meeting.org.controller;

import com.zhanshuihua.meeting.common.PageResult;
import com.zhanshuihua.meeting.common.Result;
import com.zhanshuihua.meeting.org.dto.UserForm;
import com.zhanshuihua.meeting.org.dto.UserVO;
import com.zhanshuihua.meeting.org.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @GetMapping("/page")
    public Result<PageResult<UserVO>> page(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) Long deptId,
            @RequestParam(required = false) String keyword) {
        return Result.ok(userService.page(page, size, deptId, keyword));
    }

    @GetMapping("/{id}")
    public Result<UserVO> detail(@PathVariable Long id) {
        return Result.ok(userService.detail(id));
    }

    @PostMapping
    public Result<Long> create(@RequestBody @Valid UserForm form,
                               @RequestParam(required = false) Long operatorId) {
        return Result.ok(userService.create(form, operatorId));
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody @Valid UserForm form,
                               @RequestParam(required = false) Long operatorId) {
        userService.update(id, form, operatorId);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id,
                               @RequestParam(required = false) Long operatorId) {
        userService.delete(id, operatorId);
        return Result.ok();
    }
}
