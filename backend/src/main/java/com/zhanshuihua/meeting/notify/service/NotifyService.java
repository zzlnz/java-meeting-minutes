package com.zhanshuihua.meeting.notify.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zhanshuihua.meeting.notify.entity.NotifyMessage;
import com.zhanshuihua.meeting.notify.mapper.NotifyMessageMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class NotifyService {

    private final NotifyMessageMapper mapper;

    /**
     * 幂等发送：同一个用户 + 同一个类型 + 同一个业务对象，只发一次。
     */
    public void send(Long userId, String type, String title, String content, String bizType, Long bizId) {
        if (userId == null) {
            return;
        }
        Long exists = mapper.selectCount(Wrappers.<NotifyMessage>lambdaQuery()
                .eq(NotifyMessage::getUserId, userId)
                .eq(NotifyMessage::getType, type)
                .eq(NotifyMessage::getBizId, bizId));
        if (exists != null && exists > 0) {
            return;
        }
        NotifyMessage message = new NotifyMessage();
        message.setUserId(userId);
        message.setType(type);
        message.setTitle(title);
        message.setContent(content);
        message.setBizType(bizType);
        message.setBizId(bizId);
        message.setReadFlag(0);
        try {
            mapper.insert(message);
        } catch (DuplicateKeyException ignored) {
            // 并发下唯一索引 uk_user_type_biz 会拦截重复插入，视为已发送
        }
    }

    public List<NotifyMessage> list(Long userId, Integer readFlag, int limit) {
        LambdaQueryWrapper<NotifyMessage> queryWrapper = Wrappers.<NotifyMessage>lambdaQuery()
                .eq(NotifyMessage::getUserId, userId)
                .orderByDesc(NotifyMessage::getId)
                .last("limit " + Math.max(1, Math.min(limit, 100)));
        if (readFlag != null) {
            queryWrapper.eq(NotifyMessage::getReadFlag, readFlag);
        }
        return mapper.selectList(queryWrapper);
    }

    public Long unreadCount(Long userId) {
        return mapper.selectCount(Wrappers.<NotifyMessage>lambdaQuery()
                .eq(NotifyMessage::getUserId, userId)
                .eq(NotifyMessage::getReadFlag, 0));
    }

    public void markRead(Long id, Long userId) {
        NotifyMessage message = mapper.selectById(id);
        if (message == null || !message.getUserId().equals(userId)) {
            return;
        }
        message.setReadFlag(1);
        message.setReadAt(LocalDateTime.now());
        mapper.updateById(message);
    }

    public void markAllRead(Long userId) {
        mapper.update(null, Wrappers.<NotifyMessage>lambdaUpdate()
                .eq(NotifyMessage::getUserId, userId)
                .eq(NotifyMessage::getReadFlag, 0)
                .set(NotifyMessage::getReadFlag, 1)
                .set(NotifyMessage::getReadAt, LocalDateTime.now()));
    }
}
