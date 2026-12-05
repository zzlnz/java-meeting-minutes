package com.zhanshuihua.meeting.org.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.common.PageResult;
import com.zhanshuihua.meeting.org.dto.UserForm;
import com.zhanshuihua.meeting.org.dto.UserVO;
import com.zhanshuihua.meeting.org.entity.SysDept;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysDeptMapper;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class UserService {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();
    private static final Set<String> ROLES = Set.of("ADMIN", "MANAGER", "EMPLOYEE");

    private final SysUserMapper userMapper;
    private final SysDeptMapper deptMapper;

    public PageResult<UserVO> page(long page, long size, Long deptId, String keyword) {
        LambdaQueryWrapper<SysUser> queryWrapper = Wrappers.<SysUser>lambdaQuery();
        if (deptId != null) {
            queryWrapper.eq(SysUser::getDeptId, deptId);
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            queryWrapper.and(w -> w.like(SysUser::getName, kw).or().like(SysUser::getAccount, kw));
        }
        queryWrapper.orderByAsc(SysUser::getId);

        long safePage = Math.max(page, 1);
        long safeSize = Math.min(Math.max(size, 1), 100);
        Page<SysUser> pageResult = userMapper.selectPage(new Page<>(safePage, safeSize), queryWrapper);
        return PageResult.of(pageResult.getTotal(), pageResult.getCurrent(),
                pageResult.getSize(), toVOList(pageResult.getRecords()));
    }

    public UserVO detail(Long id) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(404, "员工不存在");
        }
        return toVOList(List.of(user)).get(0);
    }

    public Long create(UserForm form, Long operatorId) {
        checkAdmin(operatorId);
        Long exists = userMapper.selectCount(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getAccount, form.getAccount()));
        if (exists != null && exists > 0) {
            throw new BizException(409, "账号已存在");
        }
        checkDept(form.getDeptId());

        SysUser user = new SysUser();
        user.setDeptId(form.getDeptId());
        user.setName(form.getName().trim());
        user.setAccount(form.getAccount().trim());
        String rawPwd = StringUtils.hasText(form.getPassword()) ? form.getPassword() : "123456";
        user.setPassword(ENCODER.encode(rawPwd));
        user.setRole(normalizeRole(form.getRole()));
        user.setEmail(form.getEmail());
        user.setStatus(form.getStatus() == null ? 1 : form.getStatus());
        userMapper.insert(user);
        return user.getId();
    }

    public void update(Long id, UserForm form, Long operatorId) {
        checkAdmin(operatorId);
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(404, "员工不存在");
        }
        if (StringUtils.hasText(form.getAccount()) && !form.getAccount().trim().equals(user.getAccount())) {
            Long dup = userMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                    .eq(SysUser::getAccount, form.getAccount().trim())
                    .ne(SysUser::getId, id));
            if (dup != null && dup > 0) {
                throw new BizException(409, "账号已存在");
            }
            user.setAccount(form.getAccount().trim());
        }
        if (form.getDeptId() != null) {
            checkDept(form.getDeptId());
            user.setDeptId(form.getDeptId());
        }
        if (StringUtils.hasText(form.getName())) {
            user.setName(form.getName().trim());
        }
        if (StringUtils.hasText(form.getPassword())) {
            user.setPassword(ENCODER.encode(form.getPassword()));
        }
        if (StringUtils.hasText(form.getRole())) {
            user.setRole(normalizeRole(form.getRole()));
        }
        if (form.getEmail() != null) {
            user.setEmail(form.getEmail());
        }
        if (form.getStatus() != null) {
            user.setStatus(form.getStatus());
        }
        userMapper.updateById(user);
    }

    public void delete(Long id, Long operatorId) {
        checkAdmin(operatorId);
        if (userMapper.selectById(id) == null) {
            throw new BizException(404, "员工不存在");
        }
        userMapper.deleteById(id);
    }

    private void checkAdmin(Long operatorId) {
        SysUser operator = operatorId == null ? null : userMapper.selectById(operatorId);
        if (operator == null) {
            throw new BizException(401, "操作人不存在");
        }
        if (!"ADMIN".equals(operator.getRole())) {
            throw new BizException(403, "只有管理员可以维护员工");
        }
    }

    private void checkDept(Long deptId) {
        if (deptId != null && deptMapper.selectById(deptId) == null) {
            throw new BizException("所属部门不存在");
        }
    }

    private String normalizeRole(String role) {
        if (!StringUtils.hasText(role)) {
            return "EMPLOYEE";
        }
        String normalizedRole = role.trim().toUpperCase();
        if (!ROLES.contains(normalizedRole)) {
            throw new BizException("角色只能是 ADMIN / MANAGER / EMPLOYEE");
        }
        return normalizedRole;
    }

    private List<UserVO> toVOList(List<SysUser> users) {
        Set<Long> deptIds = users.stream()
                .map(SysUser::getDeptId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(HashSet::new));
        Map<Long, String> deptNames = deptIds.isEmpty()
                ? java.util.Collections.emptyMap()
                : deptMapper.selectBatchIds(deptIds).stream()
                        .collect(Collectors.toMap(SysDept::getId, SysDept::getName));

        return users.stream().map(user -> {
            UserVO vo = new UserVO();
            vo.setId(user.getId());
            vo.setDeptId(user.getDeptId());
            vo.setDeptName(user.getDeptId() == null ? null : deptNames.get(user.getDeptId()));
            vo.setName(user.getName());
            vo.setAccount(user.getAccount());
            vo.setRole(user.getRole());
            vo.setEmail(user.getEmail());
            vo.setStatus(user.getStatus());
            return vo;
        }).collect(Collectors.toList());
    }
}
