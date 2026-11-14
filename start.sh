#!/usr/bin/env bash
set -e

cd "$(dirname "$0")/backend"

export HF_ENDPOINT="${HF_ENDPOINT:-https://hf-mirror.com}"

echo "== 检查 MySQL =="
if [ -n "${MYSQL_ROOT_PASSWORD:-}" ]; then
  if ! /opt/homebrew/opt/mysql@8.4/bin/mysqladmin -uroot -p"$MYSQL_ROOT_PASSWORD" ping >/dev/null 2>&1; then
    echo "MySQL 未启动，尝试 brew services start mysql@8.4"
    brew services start mysql@8.4
    sleep 3
  fi
else
  echo "未设置 MYSQL_ROOT_PASSWORD，跳过 MySQL 状态检查"
fi

echo "== 检查 Ollama =="
if ! curl -s -m 3 http://127.0.0.1:11434/api/tags >/dev/null; then
  echo "Ollama 未启动，请另开终端执行: ollama serve"
fi

if [ ! -f target/meeting-ai-0.0.1-SNAPSHOT.jar ]; then
  echo "== 首次构建 =="
  mvn -DskipTests package
fi

echo "== 启动 http://localhost:8080 =="
java -jar target/meeting-ai-0.0.1-SNAPSHOT.jar
