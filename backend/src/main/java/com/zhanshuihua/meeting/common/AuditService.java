package com.zhanshuihua.meeting.common;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zhanshuihua.meeting.common.mapper.OperationLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AuditService {

    private final OperationLogMapper operationLogMapper;

    public void record(Long userId, String module, String action, Long bizId, String detail) {
        OperationLog log = new OperationLog();
        log.setUserId(userId);
        log.setModule(module);
        log.setAction(action);
        log.setBizId(bizId);
        log.setDetail(detail);
        operationLogMapper.insert(log);
    }

    public List<OperationLog> recent(int limit) {
        return operationLogMapper.selectList(Wrappers.<OperationLog>lambdaQuery()
                .orderByDesc(OperationLog::getId)
                .last("limit " + Math.max(1, Math.min(limit, 200))));
    }
}
