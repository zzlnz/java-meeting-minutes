package com.zhanshuihua.meeting.org.controller;

import com.zhanshuihua.meeting.common.Result;
import com.zhanshuihua.meeting.org.dto.DeptForm;
import com.zhanshuihua.meeting.org.dto.DeptTreeVO;
import com.zhanshuihua.meeting.org.service.DeptService;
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

import java.util.List;

@RestController
@RequestMapping("/api/dept")
@RequiredArgsConstructor
public class DeptController {

    private final DeptService deptService;

    @GetMapping("/tree")
    public Result<List<DeptTreeVO>> tree() {
        return Result.ok(deptService.tree());
    }

    @PostMapping
    public Result<Long> create(@RequestBody @Valid DeptForm form,
                               @RequestParam(required = false) Long operatorId) {
        return Result.ok(deptService.create(form, operatorId));
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody @Valid DeptForm form,
                               @RequestParam(required = false) Long operatorId) {
        deptService.update(id, form, operatorId);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id,
                               @RequestParam(required = false) Long operatorId) {
        deptService.delete(id, operatorId);
        return Result.ok();
    }
}
