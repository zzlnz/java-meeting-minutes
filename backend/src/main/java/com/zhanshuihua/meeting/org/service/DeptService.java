package com.zhanshuihua.meeting.org.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.org.dto.DeptForm;
import com.zhanshuihua.meeting.org.dto.DeptTreeVO;
import com.zhanshuihua.meeting.org.entity.SysDept;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysDeptMapper;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DeptService {

    private final SysDeptMapper deptMapper;
    private final SysUserMapper userMapper;

    /**
     * 一次性查出全部部门，在内存里拼树。部门数量是几十级别，不值得递归查库。
     */
    public List<DeptTreeVO> tree() {
        List<SysDept> depts = deptMapper.selectList(
                Wrappers.<SysDept>lambdaQuery()
                        .orderByAsc(SysDept::getSortOrder)
                        .orderByAsc(SysDept::getId));

        Set<Long> leaderIds = depts.stream()
                .map(SysDept::getLeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(HashSet::new));

        Map<Long, String> leaderNames = leaderIds.isEmpty()
                ? Collections.emptyMap()
                : userMapper.selectBatchIds(leaderIds).stream()
                        .collect(Collectors.toMap(SysUser::getId, SysUser::getName, (a, b) -> a));

        Map<Long, DeptTreeVO> voMap = new LinkedHashMap<>();
        for (SysDept dept : depts) {
            DeptTreeVO vo = new DeptTreeVO();
            vo.setId(dept.getId());
            vo.setParentId(dept.getParentId());
            vo.setName(dept.getName());
            vo.setLeaderId(dept.getLeaderId());
            vo.setLeaderName(dept.getLeaderId() == null ? null : leaderNames.get(dept.getLeaderId()));
            vo.setSortOrder(dept.getSortOrder());
            voMap.put(vo.getId(), vo);
        }

        List<DeptTreeVO> roots = new ArrayList<>();
        for (DeptTreeVO vo : voMap.values()) {
            Long pid = vo.getParentId();
            if (pid == null || pid == 0L || !voMap.containsKey(pid)) {
                roots.add(vo);
            } else {
                voMap.get(pid).getChildren().add(vo);
            }
        }
        return roots;
    }

    public Long create(DeptForm form, Long operatorId) {
        checkAdmin(operatorId);
        Long parentId = form.getParentId() == null ? 0L : form.getParentId();
        if (parentId != 0L && deptMapper.selectById(parentId) == null) {
            throw new BizException("上级部门不存在");
        }
        checkLeader(form.getLeaderId());
        SysDept dept = new SysDept();
        dept.setParentId(parentId);
        dept.setName(form.getName().trim());
        dept.setLeaderId(form.getLeaderId());
        dept.setSortOrder(form.getSortOrder() == null ? 0 : form.getSortOrder());
        dept.setStatus(form.getStatus() == null ? 1 : form.getStatus());
        deptMapper.insert(dept);
        return dept.getId();
    }

    public void update(Long id, DeptForm form, Long operatorId) {
        checkAdmin(operatorId);
        SysDept dept = deptMapper.selectById(id);
        if (dept == null) {
            throw new BizException(404, "部门不存在");
        }
        if (form.getParentId() != null && form.getParentId() != 0L) {
            if (form.getParentId().equals(id)) {
                throw new BizException("上级部门不能是自己");
            }
            if (deptMapper.selectById(form.getParentId()) == null) {
                throw new BizException("上级部门不存在");
            }
            checkParentCycle(id, form.getParentId());
            dept.setParentId(form.getParentId());
        }
        if (form.getLeaderId() != null && form.getLeaderId() != 0L) {
            checkLeader(form.getLeaderId());
        }
        if (StringUtils.hasText(form.getName())) {
            dept.setName(form.getName().trim());
        }
        if (form.getLeaderId() != null) {
            if (form.getLeaderId() == 0L) {
                // MyBatis-Plus updateById 默认忽略 null，清空负责人需显式 set
                dept.setLeaderId(null);
                deptMapper.update(null, Wrappers.<SysDept>lambdaUpdate()
                        .eq(SysDept::getId, id)
                        .set(SysDept::getLeaderId, null));
            } else {
                dept.setLeaderId(form.getLeaderId());
            }
        }
        if (form.getSortOrder() != null) {
            dept.setSortOrder(form.getSortOrder());
        }
        if (form.getStatus() != null) {
            dept.setStatus(form.getStatus());
        }
        deptMapper.updateById(dept);
    }

    public void delete(Long id, Long operatorId) {
        checkAdmin(operatorId);
        if (deptMapper.selectById(id) == null) {
            throw new BizException(404, "部门不存在");
        }
        Long children = deptMapper.selectCount(
                Wrappers.<SysDept>lambdaQuery().eq(SysDept::getParentId, id));
        if (children != null && children > 0) {
            throw new BizException("该部门下还有子部门，不能删除");
        }
        Long users = userMapper.selectCount(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getDeptId, id));
        if (users != null && users > 0) {
            throw new BizException("该部门下还有员工，不能删除");
        }
        deptMapper.deleteById(id);
    }

    private void checkAdmin(Long operatorId) {
        SysUser operator = operatorId == null ? null : userMapper.selectById(operatorId);
        if (operator == null) {
            throw new BizException(401, "操作人不存在");
        }
        if (!"ADMIN".equals(operator.getRole())) {
            throw new BizException(403, "只有管理员可以维护部门");
        }
    }

    /** 负责人必须是存在且在职的员工 */
    private void checkLeader(Long leaderId) {
        if (leaderId == null) {
            return;
        }
        SysUser user = userMapper.selectById(leaderId);
        if (user == null || !Objects.equals(user.getStatus(), 1)) {
            throw new BizException("部门负责人不存在或已离职");
        }
    }

    /** 防止把部门挂到自己的子孙下面，形成环 */
    private void checkParentCycle(Long id, Long parentId) {
        Long cursor = parentId;
        int guard = 0;
        while (cursor != null && cursor != 0L && guard++ < 100) {
            if (cursor.equals(id)) {
                throw new BizException("上级部门不能是自己的下级部门");
            }
            SysDept parent = deptMapper.selectById(cursor);
            cursor = parent == null ? 0L : parent.getParentId();
        }
    }
}
