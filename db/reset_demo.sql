-- 清空业务数据，保留部门与员工，方便答辩前重跑演示
-- 用法：mysql -umeeting -p meeting_ai < db/reset_demo.sql（密码交互输入，不写入仓库）

SET FOREIGN_KEY_CHECKS = 0;

DELETE FROM todo_item;
DELETE FROM notify_message;
DELETE FROM meeting_minutes;
DELETE FROM meeting_participant;
DELETE FROM meeting_file;
DELETE FROM meeting;
DELETE FROM ai_call_log;
DELETE FROM ai_artifact;
DELETE FROM ai_batch_item;
DELETE FROM ai_task;
DELETE FROM operation_log;

ALTER TABLE todo_item AUTO_INCREMENT = 1;
ALTER TABLE notify_message AUTO_INCREMENT = 1;
ALTER TABLE meeting_minutes AUTO_INCREMENT = 1;
ALTER TABLE meeting_participant AUTO_INCREMENT = 1;
ALTER TABLE meeting_file AUTO_INCREMENT = 1;
ALTER TABLE meeting AUTO_INCREMENT = 1;
ALTER TABLE ai_call_log AUTO_INCREMENT = 1;
ALTER TABLE ai_artifact AUTO_INCREMENT = 1;
ALTER TABLE ai_batch_item AUTO_INCREMENT = 1;
ALTER TABLE ai_task AUTO_INCREMENT = 1;
ALTER TABLE operation_log AUTO_INCREMENT = 1;

SET FOREIGN_KEY_CHECKS = 1;
