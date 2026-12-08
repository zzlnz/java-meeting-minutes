-- 分块抽取缺口：某几块失败时记录下来，其余分块照常生成纪要
ALTER TABLE `meeting_minutes`
  ADD COLUMN `gaps` LONGTEXT NULL COMMENT '分块抽取缺口 JSON 数组（chunkIndex/total/errorMsg）';
