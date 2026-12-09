-- ============================================================
-- 会议纪要 AI 全流程评测数据 SQL 导出脚本
-- 数据库: meeting_ai (MySQL 8.x)
--
-- 用法（PowerShell）：
--   Get-Content -Encoding UTF8 scripts/benchmark/export_benchmark.sql | mysql -u meeting -p --default-character-set=utf8mb4 --table meeting_ai
--
-- 说明：
--   默认筛选标题以 '[BENCH]%' 开头的自动化评测会议；
--   如需查看全库所有历史 AI 任务，把各查询中的 WHERE m.title LIKE '[BENCH]%' 注释掉即可。
-- ============================================================

USE meeting_ai;

-- ------------------------------------------------------------
-- 查询 1：评测任务全维度总览（速度 + Token + 分块 + 质量 + 置信度）
-- ------------------------------------------------------------
SELECT
    m.id                                                          AS meeting_id,
    CASE
        WHEN m.title LIKE '[BENCH][cloud]%'            THEN 'cloud'
        WHEN m.title LIKE '[BENCH][local]%'            THEN 'local'
        WHEN m.title LIKE '[BENCH][hybrid_cloud_asr]%' THEN 'hybrid_cloud_asr'
        WHEN m.title LIKE '[BENCH][hybrid_local_asr]%' THEN 'hybrid_local_asr'
        ELSE 'other'
    END                                                           AS mode,
    m.title                                                       AS meeting_title,
    mf.original_name                                              AS file_name,
    mf.category                                                   AS category,
    ROUND(mf.file_size / 1048576.0, 2)                            AS file_mb,
    t.task_no                                                     AS task_no,
    t.status                                                      AS status,
    COALESCE(t.asr_model, IF(mf.category = 'TEXT', '跳过(纯文本)', '-')) AS asr_model,
    t.model                                                       AS llm_model,
    ROUND(COALESCE(t.asr_cost_ms, 0) / 1000.0, 2)                 AS asr_s,
    ROUND(COALESCE(t.llm_cost_ms, 0) / 1000.0, 2)                 AS llm_s,
    ROUND(COALESCE(t.cost_ms, 0) / 1000.0, 2)                     AS total_s,
    COALESCE(seg.chunk_count, 0)                                  AS chunks,
    COALESCE(cl.llm_calls, 0)                                     AS llm_calls,
    COALESCE(cl.token_in, 0)                                      AS token_in,
    COALESCE(cl.token_out, 0)                                     AS token_out,
    COALESCE(mm.topics_cnt, 0)                                    AS topics_cnt,
    COALESCE(mm.decisions_cnt, 0)                                 AS decisions_cnt,
    COALESCE(td.todos_cnt, 0)                                     AS todos_cnt,
    COALESCE(td.assigned_cnt, 0)                                  AS assigned_cnt,
    COALESCE(td.due_resolved_cnt, 0)                              AS due_cnt,
    COALESCE(td.quote_cnt, 0)                                     AS quote_cnt,
    COALESCE(td.capped_050_cnt, 0)                                AS capped_050,
    td.avg_conf                                                   AS avg_conf,
    td.min_conf                                                   AS min_conf,
    COALESCE(rev.issue_count, 0)                                  AS review_issues,
    t.finished_at                                                 AS finished_at
FROM ai_task t
JOIN meeting m
  ON m.id = t.biz_id
LEFT JOIN meeting_file mf
  ON mf.task_no = t.task_no
LEFT JOIN (
    SELECT
        mm1.meeting_id,
        JSON_LENGTH(NULLIF(mm1.topics, ''))    AS topics_cnt,
        JSON_LENGTH(NULLIF(mm1.decisions, '')) AS decisions_cnt
    FROM meeting_minutes mm1
    INNER JOIN (
        SELECT meeting_id, MAX(version) AS max_ver
        FROM meeting_minutes
        GROUP BY meeting_id
    ) mm2 ON mm1.meeting_id = mm2.meeting_id AND mm1.version = mm2.max_ver
) mm ON mm.meeting_id = m.id
LEFT JOIN (
    SELECT
        meeting_id,
        COUNT(*)                                                          AS todos_cnt,
        SUM(CASE WHEN assignee_id IS NOT NULL THEN 1 ELSE 0 END)          AS assigned_cnt,
        SUM(CASE WHEN due_time IS NOT NULL THEN 1 ELSE 0 END)             AS due_resolved_cnt,
        SUM(CASE WHEN COALESCE(TRIM(source_quote), '') <> '' THEN 1 ELSE 0 END) AS quote_cnt,
        SUM(CASE WHEN confidence IS NOT NULL AND confidence <= 0.50 THEN 1 ELSE 0 END) AS capped_050_cnt,
        ROUND(AVG(confidence), 3)                                         AS avg_conf,
        MIN(confidence)                                                   AS min_conf
    FROM todo_item
    WHERE source = 'AI'
    GROUP BY meeting_id
) td ON td.meeting_id = m.id
LEFT JOIN (
    SELECT
        task_id,
        COUNT(*)           AS llm_calls,
        SUM(token_in)      AS token_in,
        SUM(token_out)     AS token_out
    FROM ai_call_log
    GROUP BY task_id
) cl ON cl.task_id = t.id
LEFT JOIN (
    SELECT
        task_id,
        MAX(CAST(JSON_UNQUOTE(JSON_EXTRACT(payload, '$.count')) AS UNSIGNED)) AS chunk_count
    FROM ai_artifact
    WHERE stage = 'SEGMENT' AND JSON_VALID(payload)
    GROUP BY task_id
) seg ON seg.task_id = t.id
LEFT JOIN (
    SELECT
        task_id,
        MAX(JSON_LENGTH(JSON_EXTRACT(payload, '$.issues'))) AS issue_count
    FROM ai_artifact
    WHERE stage = 'REVIEW' AND JSON_VALID(payload)
    GROUP BY task_id
) rev ON rev.task_id = t.id
WHERE m.title LIKE '[BENCH]%'
ORDER BY t.id ASC;


-- ------------------------------------------------------------
-- 查询 2：同样本 云端 vs 本地 横向加速比对比（各取最新一次成功任务）
-- ------------------------------------------------------------
WITH bench_latest AS (
    SELECT
        mf.original_name AS file_name,
        mf.category      AS category,
        CASE
            WHEN m.title LIKE '[BENCH][cloud]%' THEN 'cloud'
            WHEN m.title LIKE '[BENCH][local]%' THEN 'local'
        END              AS mode,
        t.asr_cost_ms,
        t.llm_cost_ms,
        t.cost_ms,
        t.asr_model,
        t.model          AS llm_model,
        ROW_NUMBER() OVER (
            PARTITION BY mf.original_name,
                         CASE
                             WHEN m.title LIKE '[BENCH][cloud]%' THEN 'cloud'
                             WHEN m.title LIKE '[BENCH][local]%' THEN 'local'
                         END
            ORDER BY t.id DESC
        ) AS rn
    FROM ai_task t
    JOIN meeting m       ON m.id = t.biz_id
    JOIN meeting_file mf ON mf.task_no = t.task_no
    WHERE t.status IN ('SUCCESS', 'PARTIAL_SUCCESS')
      AND (m.title LIKE '[BENCH][cloud]%' OR m.title LIKE '[BENCH][local]%')
)
SELECT
    c.file_name                                                   AS file_name,
    c.category                                                    AS category,
    ROUND(COALESCE(c.asr_cost_ms, 0) / 1000.0, 2)                 AS cloud_asr_s,
    ROUND(COALESCE(l.asr_cost_ms, 0) / 1000.0, 2)                 AS local_asr_s,
    CASE
        WHEN COALESCE(c.asr_cost_ms, 0) > 0 AND COALESCE(l.asr_cost_ms, 0) > 0
        THEN CONCAT(ROUND(l.asr_cost_ms / c.asr_cost_ms, 2), 'x')
        ELSE '-'
    END                                                           AS asr_speedup,
    ROUND(COALESCE(c.llm_cost_ms, 0) / 1000.0, 2)                 AS cloud_llm_s,
    ROUND(COALESCE(l.llm_cost_ms, 0) / 1000.0, 2)                 AS local_llm_s,
    ROUND(COALESCE(c.cost_ms, 0) / 1000.0, 2)                     AS cloud_total_s,
    ROUND(COALESCE(l.cost_ms, 0) / 1000.0, 2)                     AS local_total_s,
    CASE
        WHEN COALESCE(c.cost_ms, 0) > 0 AND COALESCE(l.cost_ms, 0) > 0
        THEN CONCAT(ROUND(l.cost_ms / c.cost_ms, 2), 'x')
        ELSE '-'
    END                                                           AS total_speedup
FROM bench_latest c
JOIN bench_latest l
  ON c.file_name = l.file_name
 AND c.mode = 'cloud' AND c.rn = 1
 AND l.mode = 'local' AND l.rn = 1
ORDER BY c.category DESC, c.file_name ASC;


-- ------------------------------------------------------------
-- 查询 3：低置信度（<= 0.70）或无法溯源待办明细（答辩展示防幻觉案例用）
-- ------------------------------------------------------------
SELECT
    m.title                  AS meeting_title,
    COALESCE(u.name, '待指派') AS assignee_name,
    td.due_time              AS due_time,
    td.confidence            AS confidence,
    td.need_review           AS need_review,
    LEFT(td.content, 60)     AS todo_content,
    LEFT(COALESCE(td.source_quote, '（空）'), 60) AS source_quote
FROM todo_item td
JOIN meeting m      ON m.id = td.meeting_id
LEFT JOIN sys_user u ON u.id = td.assignee_id
WHERE m.title LIKE '[BENCH]%'
  AND td.source = 'AI'
  AND (td.confidence <= 0.70 OR td.assignee_id IS NULL OR td.due_time IS NULL)
ORDER BY td.confidence ASC, td.id ASC;


-- ------------------------------------------------------------
-- 附录（默认注释）：如需清空所有 [BENCH] 评测数据，取消注释后手动执行
-- 注意：不会影响正式演示数据。
-- ------------------------------------------------------------
/*
DELETE a FROM ai_artifact a
  JOIN ai_task t ON t.id = a.task_id
  JOIN meeting m ON m.id = t.biz_id
  WHERE m.title LIKE '[BENCH]%';

DELETE c FROM ai_call_log c
  JOIN ai_task t ON t.id = c.task_id
  JOIN meeting m ON m.id = t.biz_id
  WHERE m.title LIKE '[BENCH]%';

DELETE bi FROM ai_batch_item bi
  JOIN ai_task t ON t.task_no = bi.batch_task_no
  JOIN meeting m ON m.id = t.biz_id
  WHERE m.title LIKE '[BENCH]%';

DELETE t FROM ai_task t
  JOIN meeting m ON m.id = t.biz_id
  WHERE m.title LIKE '[BENCH]%';

DELETE td FROM todo_item td
  JOIN meeting m ON m.id = td.meeting_id
  WHERE m.title LIKE '[BENCH]%';

DELETE mm FROM meeting_minutes mm
  JOIN meeting m ON m.id = mm.meeting_id
  WHERE m.title LIKE '[BENCH]%';

DELETE mf FROM meeting_file mf
  JOIN meeting m ON m.id = mf.meeting_id
  WHERE m.title LIKE '[BENCH]%';

DELETE mp FROM meeting_participant mp
  JOIN meeting m ON m.id = mp.meeting_id
  WHERE m.title LIKE '[BENCH]%';

DELETE FROM meeting
  WHERE title LIKE '[BENCH]%';
*/
