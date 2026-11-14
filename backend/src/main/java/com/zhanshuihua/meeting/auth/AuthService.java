package com.zhanshuihua.meeting.auth;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.org.dto.UserVO;
import com.zhanshuihua.meeting.org.entity.SysDept;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysDeptMapper;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();

    private final SysUserMapper userMapper;
    private final SysDeptMapper deptMapper;

    @Data
    public static class LoginForm {
        private String account;
        private String password;
    }

    public UserVO login(LoginForm form) {
        if (form == null || form.getAccount() == null || form.getPassword() == null) {
            throw new BizException(400, "请输入账号和密码");
        }
        SysUser u = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getAccount, form.getAccount().trim()));
        if (u == null || !ENCODER.matches(form.getPassword(), u.getPassword())) {
            throw new BizException(401, "账号或密码错误");
        }
        if (u.getStatus() != null && u.getStatus() == 0) {
            throw new BizException(403, "账号已停用");
        }

        UserVO vo = new UserVO();
        vo.setId(u.getId());
        vo.setName(u.getName());
        vo.setAccount(u.getAccount());
        vo.setRole(u.getRole());
        vo.setDeptId(u.getDeptId());
        vo.setEmail(u.getEmail());
        vo.setStatus(u.getStatus());
        if (u.getDeptId() != null) {
            SysDept d = deptMapper.selectById(u.getDeptId());
            vo.setDeptName(d == null ? null : d.getName());
        }
        return vo;
    }
}
