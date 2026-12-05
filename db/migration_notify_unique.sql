-- 站内信幂等唯一索引：同一接收人 + 同一消息类型 + 同一业务对象只允许一条
-- 执行前先清理历史重复数据，保留 id 最小的一条

DELETE duplicate_row
FROM notify_message duplicate_row
INNER JOIN notify_message keep_row
        ON duplicate_row.user_id = keep_row.user_id
       AND duplicate_row.type = keep_row.type
       AND duplicate_row.biz_id = keep_row.biz_id
       AND duplicate_row.id > keep_row.id
WHERE duplicate_row.biz_id IS NOT NULL;

ALTER TABLE notify_message
    ADD UNIQUE KEY uk_user_type_biz (user_id, type, biz_id);
