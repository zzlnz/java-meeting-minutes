package com.zhanshuihua.meeting.notify.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zhanshuihua.meeting.notify.entity.NotifyMessage;
import com.zhanshuihua.meeting.notify.mapper.NotifyMessageMapper;
import lombok.RequiredArgsConstructor;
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
        NotifyMessage m = new NotifyMessage();
        m.setUserId(userId);
        m.setType(type);
        m.setTitle(title);
        m.setContent(content);
        m.setBizType(bizType);
        m.setBizId(bizId);
        m.setReadFlag(0);
        mapper.insert(m);
    }

    public List<NotifyMessage> list(Long userId, Integer readFlag, int limit) {
        var qw = Wrappers.<NotifyMessage>lambdaQuery()
                .eq(NotifyMessage::getUserId, userId)
                .orderByDesc(NotifyMessage::getId)
                .last("limit " + Math.max(1, Math.min(limit, 100)));
        if (readFlag != null) {
            qw.eq(NotifyMessage::getReadFlag, readFlag);
        }
        return mapper.selectList(qw);
    }

    public Long unreadCount(Long userId) {
        return mapper.selectCount(Wrappers.<NotifyMessage>lambdaQuery()
                .eq(NotifyMessage::getUserId, userId)
                .eq(NotifyMessage::getReadFlag, 0));
    }

    public void markRead(Long id, Long userId) {
        NotifyMessage m = mapper.selectById(id);
        if (m == null || !m.getUserId().equals(userId)) {
            return;
        }
        m.setReadFlag(1);
        m.setReadAt(LocalDateTime.now());
        mapper.updateById(m);
    }

    public void markAllRead(Long userId) {
        mapper.update(null, Wrappers.<NotifyMessage>lambdaUpdate()
                .eq(NotifyMessage::getUserId, userId)
                .eq(NotifyMessage::getReadFlag, 0)
                .set(NotifyMessage::getReadFlag, 1)
                .set(NotifyMessage::getReadAt, LocalDateTime.now()));
    }
}
