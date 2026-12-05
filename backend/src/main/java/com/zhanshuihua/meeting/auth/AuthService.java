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
        SysUser user = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getAccount, form.getAccount().trim()));
        if (user == null || !ENCODER.matches(form.getPassword(), user.getPassword())) {
            throw new BizException(401, "账号或密码错误");
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(403, "账号已停用");
        }
        return toVO(user);
    }

    /** 根据会话中的用户 id 恢复当前用户，供 /api/auth/session 使用 */
    public UserVO currentUser(Long userId) {
        SysUser user = userId == null ? null : userMapper.selectById(userId);
        if (user == null || (user.getStatus() != null && user.getStatus() == 0)) {
            throw new BizException(401, "会话已失效");
        }
        return toVO(user);
    }

    private UserVO toVO(SysUser user) {
        UserVO vo = new UserVO();
        vo.setId(user.getId());
        vo.setName(user.getName());
        vo.setAccount(user.getAccount());
        vo.setRole(user.getRole());
        vo.setDeptId(user.getDeptId());
        vo.setEmail(user.getEmail());
        vo.setStatus(user.getStatus());
        if (user.getDeptId() != null) {
            SysDept dept = deptMapper.selectById(user.getDeptId());
            vo.setDeptName(dept == null ? null : dept.getName());
        }
        return vo;
    }
}
