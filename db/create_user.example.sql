-- 复制为 db/create_user.local.sql（该文件不提交到 Git）
-- 把 <LOCAL_DB_PASSWORD> 替换成本机数据库密码后再执行。
-- 用法：mysql -uroot -p < db/create_user.local.sql

CREATE USER IF NOT EXISTS 'meeting'@'localhost'
  IDENTIFIED BY '<LOCAL_DB_PASSWORD>';

GRANT ALL PRIVILEGES ON meeting_ai.* TO 'meeting'@'localhost';
FLUSH PRIVILEGES;
