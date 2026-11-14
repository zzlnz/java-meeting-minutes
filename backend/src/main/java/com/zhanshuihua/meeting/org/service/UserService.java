package com.zhanshuihua.meeting.org.service;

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
        var qw = Wrappers.<SysUser>lambdaQuery();
        if (deptId != null) {
            qw.eq(SysUser::getDeptId, deptId);
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            qw.and(w -> w.like(SysUser::getName, kw).or().like(SysUser::getAccount, kw));
        }
        qw.orderByAsc(SysUser::getId);

        Page<SysUser> p = userMapper.selectPage(new Page<>(page, size), qw);
        return PageResult.of(p.getTotal(), p.getCurrent(), p.getSize(), toVOList(p.getRecords()));
    }

    public UserVO detail(Long id) {
        SysUser u = userMapper.selectById(id);
        if (u == null) {
            throw new BizException(404, "员工不存在");
        }
        return toVOList(List.of(u)).get(0);
    }

    public Long create(UserForm form, Long operatorId) {
        checkAdmin(operatorId);
        Long exists = userMapper.selectCount(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getAccount, form.getAccount()));
        if (exists != null && exists > 0) {
            throw new BizException(409, "账号已存在");
        }
        checkDept(form.getDeptId());

        SysUser u = new SysUser();
        u.setDeptId(form.getDeptId());
        u.setName(form.getName().trim());
        u.setAccount(form.getAccount().trim());
        String rawPwd = StringUtils.hasText(form.getPassword()) ? form.getPassword() : "123456";
        u.setPassword(ENCODER.encode(rawPwd));
        u.setRole(normalizeRole(form.getRole()));
        u.setEmail(form.getEmail());
        u.setStatus(form.getStatus() == null ? 1 : form.getStatus());
        userMapper.insert(u);
        return u.getId();
    }

    public void update(Long id, UserForm form, Long operatorId) {
        checkAdmin(operatorId);
        SysUser u = userMapper.selectById(id);
        if (u == null) {
            throw new BizException(404, "员工不存在");
        }
        if (StringUtils.hasText(form.getAccount()) && !form.getAccount().trim().equals(u.getAccount())) {
            Long dup = userMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                    .eq(SysUser::getAccount, form.getAccount().trim())
                    .ne(SysUser::getId, id));
            if (dup != null && dup > 0) {
                throw new BizException(409, "账号已存在");
            }
            u.setAccount(form.getAccount().trim());
        }
        if (form.getDeptId() != null) {
            checkDept(form.getDeptId());
            u.setDeptId(form.getDeptId());
        }
        if (StringUtils.hasText(form.getName())) {
            u.setName(form.getName().trim());
        }
        if (StringUtils.hasText(form.getPassword())) {
            u.setPassword(ENCODER.encode(form.getPassword()));
        }
        if (StringUtils.hasText(form.getRole())) {
            u.setRole(normalizeRole(form.getRole()));
        }
        if (form.getEmail() != null) {
            u.setEmail(form.getEmail());
        }
        if (form.getStatus() != null) {
            u.setStatus(form.getStatus());
        }
        userMapper.updateById(u);
    }

    public void delete(Long id, Long operatorId) {
        checkAdmin(operatorId);
        if (userMapper.selectById(id) == null) {
            throw new BizException(404, "员工不存在");
        }
        userMapper.deleteById(id);
    }

    private void checkAdmin(Long operatorId) {
        SysUser op = operatorId == null ? null : userMapper.selectById(operatorId);
        if (op == null) {
            throw new BizException(401, "操作人不存在");
        }
        if (!"ADMIN".equals(op.getRole())) {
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
        String r = role.trim().toUpperCase();
        if (!ROLES.contains(r)) {
            throw new BizException("角色只能是 ADMIN / MANAGER / EMPLOYEE");
        }
        return r;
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

        return users.stream().map(u -> {
            UserVO vo = new UserVO();
            vo.setId(u.getId());
            vo.setDeptId(u.getDeptId());
            vo.setDeptName(u.getDeptId() == null ? null : deptNames.get(u.getDeptId()));
            vo.setName(u.getName());
            vo.setAccount(u.getAccount());
            vo.setRole(u.getRole());
            vo.setEmail(u.getEmail());
            vo.setStatus(u.getStatus());
            return vo;
        }).collect(Collectors.toList());
    }
}
