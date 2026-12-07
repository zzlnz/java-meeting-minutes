#!/usr/bin/env bash
# 会议智记 · 一键启动脚本（macOS / Linux）
# Windows 用户请双击或执行同目录的 start.bat
#
# 用法：
#   ./start.sh            启动
#   ./start.sh restart    重启
#   ./start.sh stop       停止
#   ./start.sh status     查看状态
#   ./start.sh logs       实时查看日志

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKEND="${ROOT}/backend"
JAR="${BACKEND}/target/meeting-ai-0.0.1-SNAPSHOT.jar"
PORT=8080
HEALTH_URL="http://localhost:${PORT}/api/health"
HOME_URL="http://localhost:${PORT}"
RUN_DIR="${ROOT}/.run"
LOG_DIR="${ROOT}/logs"
APP_PID_FILE="${RUN_DIR}/app.pid"
APP_LOG="${LOG_DIR}/app.log"
OLLAMA_LOG="${LOG_DIR}/ollama.log"
BUILD_LOG="${LOG_DIR}/build.log"
OS="$(uname -s)"
STEP=0
STEP_TOTAL=7
JAVA_BIN=""

if [ -t 1 ]; then
  C_GREEN=$'\033[32m'; C_RED=$'\033[31m'; C_YELLOW=$'\033[33m'; C_BLUE=$'\033[36m'; C_DIM=$'\033[2m'; C_OFF=$'\033[0m'
else
  C_GREEN=""; C_RED=""; C_YELLOW=""; C_BLUE=""; C_DIM=""; C_OFF=""
fi

info() { printf "%s[信息]%s %s\n" "$C_BLUE" "$C_OFF" "$*"; }
ok()   { printf "%s[成功]%s %s\n" "$C_GREEN" "$C_OFF" "$*"; }
warn() { printf "%s[注意]%s %s\n" "$C_YELLOW" "$C_OFF" "$*"; }
err()  { printf "%s[错误]%s %s\n" "$C_RED" "$C_OFF" "$*" >&2; }

step() {
  STEP=$((STEP + 1))
  printf "\n%s[%d/%d] %s%s\n" "$C_BLUE" "$STEP" "$STEP_TOTAL" "$*" "$C_OFF"
}

# 输出错误并给可执行的解决指引
die() {
  err "$1"; shift
  local t
  for t in "$@"; do printf "        → %s\n" "$t"; done
  exit 1
}

mkdir -p "$RUN_DIR" "$LOG_DIR"

# ---------- 通用工具 ----------

resolve_java() {
  if [ -n "${JAVA_HOME:-}" ] && [ -x "${JAVA_HOME}/bin/java" ]; then
    echo "${JAVA_HOME}/bin/java"; return 0
  fi
  if [ "$OS" = "Darwin" ] && [ -x /usr/libexec/java_home ]; then
    local jh
    jh="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
    if [ -n "$jh" ] && [ -x "$jh/bin/java" ]; then echo "$jh/bin/java"; return 0; fi
  fi
  if command -v java >/dev/null 2>&1; then command -v java; return 0; fi
  return 1
}

resolve_mvn() {
  if command -v mvn >/dev/null 2>&1; then command -v mvn; return 0; fi
  local c
  for c in \
    /opt/homebrew/bin/mvn \
    /usr/local/bin/mvn \
    /usr/bin/mvn \
    /usr/share/maven/bin/mvn \
    "$HOME"/tools/apache-maven-*/bin/mvn \
    "$HOME"/.sdkman/candidates/maven/current/bin/mvn; do
    if [ -x "$c" ]; then echo "$c"; return 0; fi
  done
  return 1
}

resolve_brew() {
  if command -v brew >/dev/null 2>&1; then command -v brew
  elif [ -x /opt/homebrew/bin/brew ]; then echo /opt/homebrew/bin/brew
  elif [ -x /usr/local/bin/brew ]; then echo /usr/local/bin/brew
  else return 1; fi
}

resolve_ollama() {
  if command -v ollama >/dev/null 2>&1; then command -v ollama
  elif [ -x /opt/homebrew/bin/ollama ]; then echo /opt/homebrew/bin/ollama
  elif [ -x /usr/local/bin/ollama ]; then echo /usr/local/bin/ollama
  else return 1; fi
}

can_connect() {
  if command -v nc >/dev/null 2>&1; then
    nc -z 127.0.0.1 "$1" >/dev/null 2>&1
  else
    (exec 3<>"/dev/tcp/127.0.0.1/$1") >/dev/null 2>&1
  fi
}

listener_pid() {
  if command -v lsof >/dev/null 2>&1; then
    lsof -nP -iTCP:"$1" -sTCP:LISTEN -t 2>/dev/null | head -1
  elif command -v ss >/dev/null 2>&1; then
    ss -ltnp 2>/dev/null | awk -v p=":$1\$" '$4 ~ p {print $NF}' | sed -E 's/.*pid=([0-9]+).*/\1/' | head -1
  fi
}

service_pid() {
  local pid=""
  if [ -f "$APP_PID_FILE" ]; then pid="$(cat "$APP_PID_FILE" 2>/dev/null || true)"; fi
  if [ -n "$pid" ] && ps -p "$pid" -o command= 2>/dev/null | grep -q "meeting-ai"; then
    echo "$pid"; return 0
  fi
  pid="$(listener_pid "$PORT" || true)"
  if [ -n "$pid" ] && ps -p "$pid" -o command= 2>/dev/null | grep -q "meeting-ai"; then
    echo "$pid"; return 0
  fi
  return 1
}

health_ok() {
  command -v curl >/dev/null 2>&1 || return 1
  curl -s -m 3 "$HEALTH_URL" 2>/dev/null | grep -q '"code":0'
}

db_tables() {
  curl -s -m 3 "$HEALTH_URL" 2>/dev/null | sed -n 's/.*"db":\([0-9][0-9]*\).*/\1/p'
}

wait_for() { # wait_for <秒> <命令...>
  local timeout="$1"; shift
  local i=0
  while [ "$i" -lt "$timeout" ]; do
    if "$@" >/dev/null 2>&1; then return 0; fi
    sleep 1; i=$((i + 1))
  done
  return 1
}

# ---------- 各启动阶段 ----------

load_env() {
  if [ -f "${ROOT}/.env" ]; then
    set -a
    # shellcheck disable=SC1090
    . "${ROOT}/.env" >/dev/null 2>&1 || warn ".env 解析失败，已跳过"
    set +a
    info "已加载环境变量：${ROOT}/.env"
  fi
  export HF_ENDPOINT="${HF_ENDPOINT:-https://hf-mirror.com}"
}

check_runtime() {
  command -v curl >/dev/null 2>&1 || die "缺少 curl，无法做健康检查" \
    "macOS：brew install curl" \
    "Ubuntu/Debian：sudo apt install -y curl"

  JAVA_BIN="$(resolve_java || true)"
  [ -n "$JAVA_BIN" ] || die "未找到 Java" \
    "安装 JDK 17：macOS 执行 brew install openjdk@17" \
    "Ubuntu/Debian 执行 sudo apt install -y openjdk-17-jdk" \
    "或设置 JAVA_HOME 指向 JDK 17"

  local major
  major="$("$JAVA_BIN" -version 2>&1 | head -1 | sed -E 's/.*"([0-9]+).*/\1/')"
  if [ -z "$major" ] || [ "$major" -lt 17 ] 2>/dev/null; then
    die "Java 版本过低（当前 ${major:-未知}），需要 17 及以上" \
      "macOS：brew install openjdk@17，并设置 JAVA_HOME" \
      "Ubuntu/Debian：sudo apt install -y openjdk-17-jdk"
  fi
  ok "Java 17 就绪：${JAVA_BIN}"

  if [ ! -f "${BACKEND}/pom.xml" ]; then
    die "未找到 backend/pom.xml，项目结构不完整" \
      "请在项目根目录执行本脚本：cd ${ROOT} && ./start.sh"
  fi
  ok "项目结构校验通过"
}

check_config() {
  local f="${BACKEND}/application-local.yml"
  if [ ! -f "$f" ]; then
    die "缺少数据库配置文件 backend/application-local.yml" \
      "cp ${BACKEND}/application-local.yml.example ${BACKEND}/application-local.yml" \
      "编辑该文件，把 <LOCAL_DB_PASSWORD> 换成 MySQL 中 meeting 账号的密码"
  fi
  if grep -Eq 'password:[[:space:]]*(<[^>]*>)?[[:space:]]*$' "$f"; then
    die "backend/application-local.yml 中数据库密码为空或仍是占位符" \
      "编辑 ${f}，把 spring.datasource.password 改成真实密码"
  fi

  local yml="${BACKEND}/src/main/resources/application.yml"
  if [ -f "$yml" ]; then
    local p
    p="$(sed -n 's/^[[:space:]]*port:[[:space:]]*\([0-9][0-9]*\).*/\1/p' "$yml" | head -1)"
    if [ -n "$p" ] && [ "$p" != "$PORT" ]; then
      PORT="$p"
      HEALTH_URL="http://localhost:${PORT}/api/health"
      HOME_URL="http://localhost:${PORT}"
      warn "application.yml 配置端口为 ${PORT}，检测端口已同步"
    fi
  fi
  ok "配置文件校验通过"
}

ensure_mysql() {
  if can_connect 3306; then
    ok "MySQL 已运行（127.0.0.1:3306）"
    return 0
  fi
  warn "MySQL 未运行，尝试自动启动…"
  if [ "$OS" = "Darwin" ]; then
    local brew; brew="$(resolve_brew || true)"
    if [ -z "$brew" ]; then
      die "未找到 brew，无法自动启动 MySQL" \
        "手动执行：brew services start mysql@8.4"
    fi
    "$brew" services start mysql@8.4 >/dev/null 2>&1 \
      || "$brew" services start mysql >/dev/null 2>&1 || true
  else
    local svc
    for svc in mysql mysqld mariadb; do
      systemctl start "$svc" >/dev/null 2>&1 && break
      sudo -n systemctl start "$svc" >/dev/null 2>&1 && break
    done
  fi
  if wait_for 40 can_connect 3306; then
    ok "MySQL 已启动"
    return 0
  fi
  die "MySQL 启动失败" \
    "macOS：brew services list 查看状态，或 brew services start mysql@8.4" \
    "Linux：sudo systemctl start mysql（或 mysqld / mariadb）" \
    "确认 3306 端口未被其它实例占用"
}

ensure_ollama() {
  if curl -s -m 2 http://127.0.0.1:11434/api/tags >/dev/null 2>&1; then
    ok "Ollama 已运行（127.0.0.1:11434）"
    return 0
  fi
  local bin; bin="$(resolve_ollama || true)"
  if [ -z "$bin" ]; then
    warn "未找到 Ollama，AI 生成功能不可用（纯业务功能不受影响）"
    return 0
  fi
  warn "Ollama 未运行，后台拉起…"
  nohup "$bin" serve >>"$OLLAMA_LOG" 2>&1 &
  echo $! > "${RUN_DIR}/ollama.pid"
  if wait_for 20 bash -c "curl -s -m 2 http://127.0.0.1:11434/api/tags >/dev/null 2>&1"; then
    ok "Ollama 已启动（日志：${OLLAMA_LOG}）"
  else
    warn "Ollama 启动超时，AI 功能可能不可用；日志：${OLLAMA_LOG}"
  fi
}

check_optional() {
  if [ "$OS" = "Darwin" ] && [ -x "$HOME/asr-env/bin/python" ]; then
    ok "本地转写环境就绪（${HOME}/asr-env）"
  elif [ "$OS" = "Darwin" ]; then
    warn "未找到 ${HOME}/asr-env，录音转写会失败；文字稿与纯业务功能不受影响"
    printf "        → 修复：python3.11 -m venv ~/asr-env && ~/asr-env/bin/pip install mlx-whisper\n"
  else
    warn "当前系统不支持 mlx-whisper，录音转写不可用；可在 application.yml 把 ai.asr.provider 改为 mock"
  fi
  if ! command -v ffmpeg >/dev/null 2>&1; then
    warn "未找到 ffmpeg，音频转码会失败"
    printf "        → macOS：brew install ffmpeg；Ubuntu/Debian：sudo apt install -y ffmpeg\n"
  fi
}

ensure_port_free() {
  if health_ok; then
    return 0
  fi
  local pid; pid="$(listener_pid "$PORT" || true)"
  if [ -n "$pid" ]; then
    if ps -p "$pid" -o command= 2>/dev/null | grep -q "meeting-ai"; then
      warn "检测到本项目的旧进程（PID ${pid}），先停止…"
      kill "$pid" 2>/dev/null || true
      wait_for 15 bash -c "! (exec 3<>/dev/tcp/127.0.0.1/${PORT}) >/dev/null 2>&1" || true
    else
      die "端口 ${PORT} 被其它程序占用（PID ${pid}）" \
        "查看占用：lsof -nP -iTCP:${PORT} -sTCP:LISTEN" \
        "结束占用：kill ${pid}" \
        "或修改 backend/src/main/resources/application.yml 的 server.port 后重试"
    fi
  elif can_connect "$PORT"; then
    die "端口 ${PORT} 已被占用（无法识别进程）" \
      "查看占用：lsof -nP -iTCP:${PORT} -sTCP:LISTEN（Linux 可用 ss -ltnp）" \
      "结束占用后重试，或修改 application.yml 的 server.port"
  fi
  ok "端口 ${PORT} 可用"
}

build_if_needed() {
  if [ -f "$JAR" ] && [ -z "$(find "$BACKEND/src" "$BACKEND/pom.xml" -newer "$JAR" -print -quit 2>/dev/null)" ]; then
    ok "构建产物为最新，跳过编译"
    return 0
  fi
  local mvn; mvn="$(resolve_mvn || true)"
  if [ -z "$mvn" ]; then
    if [ -f "$JAR" ]; then
      warn "源码比 jar 新，但未找到 Maven，继续使用已有 jar"
      return 0
    fi
    die "未找到 Maven，且 jar 不存在" \
      "macOS：brew install maven" \
      "Ubuntu/Debian：sudo apt install -y maven" \
      "或用 IDE 打包后重试"
  fi
  info "检测到源码变更，开始构建（日志：${BUILD_LOG}）…"
  ( cd "$BACKEND" && "$mvn" -B -DskipTests package ) >"$BUILD_LOG" 2>&1
  if [ $? -ne 0 ]; then
    err "构建失败，最后 30 行日志："
    tail -30 "$BUILD_LOG" >&2
    die "请根据上面的 Maven 报错修复后重试" "完整日志：${BUILD_LOG}"
  fi
  ok "构建完成"
}

# 以独立会话启动，避免终端关闭或父进程退出时被连带回收
spawn_detached() {
  local log="$1" pidfile="$2"; shift 2
  if command -v setsid >/dev/null 2>&1; then
    ( cd "$BACKEND" && setsid nohup "$@" >>"$log" 2>&1 & echo $! >"$pidfile" )
  elif command -v python3 >/dev/null 2>&1; then
    ( cd "$BACKEND" && python3 - "$log" "$pidfile" "$@" <<'PY'
import subprocess, sys
log_path, pid_path, cmd = sys.argv[1], sys.argv[2], sys.argv[3:]
with open(log_path, "ab") as f:
    p = subprocess.Popen(cmd, stdout=f, stderr=f, stdin=subprocess.DEVNULL, start_new_session=True)
with open(pid_path, "w") as f:
    f.write(str(p.pid))
PY
    )
  else
    ( cd "$BACKEND" && nohup "$@" >>"$log" 2>&1 & echo $! >"$pidfile" )
  fi
}

start_app() {
  if health_ok; then
    local pid; pid="$(service_pid || echo "未知")"
    ok "服务已在运行（PID ${pid}）"
    print_summary "$pid"
    return 0
  fi

  info "启动服务（日志：${APP_LOG}）…"
  printf '\n===== %s 启动 =====\n' "$(date '+%Y-%m-%d %H:%M:%S')" >>"$APP_LOG"
  spawn_detached "$APP_LOG" "$APP_PID_FILE" "$JAVA_BIN" -jar "$JAR"
  wait_for 5 bash -c "[ -s '${APP_PID_FILE}' ]" || warn "未能写入 PID 文件，稍后用 status 查看"

  if wait_for 120 health_ok; then
    local pid; pid="$(service_pid || echo "未知")"
    local tables; tables="$(db_tables || true)"
    if [ "${tables:-0}" = "0" ]; then
      warn "服务已启动，但数据库表数量为 0"
      printf "        → 导入表结构：mysql -uroot -p < %s/db/schema.sql\n" "$ROOT"
    fi
    ok "健康检查通过（数据库表 ${tables:-?} 张）"
    print_summary "$pid"
    open "$HOME_URL" >/dev/null 2>&1 || true
    return 0
  fi

  err "启动超时或失败，最后 40 行日志："
  tail -40 "$APP_LOG" >&2
  die "请根据上面的日志排查" "常见原因：数据库密码错误、3306 未启动、jar 损坏" "完整日志：${APP_LOG}"
}

print_summary() {
  local pid="$1"
  printf "\n%s----------------------------------------------------------------%s\n" "$C_DIM" "$C_OFF"
  printf " 启动完成  PID %s  系统 %s\n" "${pid}" "$OS"
  printf " 访问地址：%s\n" "$HOME_URL"
  printf " 健康检查：%s\n" "$HEALTH_URL"
  printf " 演示账号：chen / 123456\n"
  printf " 运行日志：%s\n" "$APP_LOG"
  printf " 停止服务：./start.sh stop\n"
  printf "%s----------------------------------------------------------------%s\n" "$C_DIM" "$C_OFF"
}

stop_app() {
  local pid; pid="$(service_pid || true)"
  if [ -z "$pid" ]; then
    info "服务未在运行"
    rm -f "$APP_PID_FILE"
    return 0
  fi
  info "停止服务（PID ${pid}）…"
  kill "$pid" 2>/dev/null || true
  if wait_for 20 bash -c "! kill -0 ${pid} 2>/dev/null"; then
    ok "已停止"
  else
    warn "进程未响应，强制结束"
    kill -9 "$pid" 2>/dev/null || true
  fi
  rm -f "$APP_PID_FILE"
}

show_status() {
  printf "\n运行环境：%s / Java %s\n" "$OS" "$("$(resolve_java || echo java)" -version 2>&1 | head -1 | sed -E 's/.*"([^"]+)".*/\1/' 2>/dev/null || echo "未知")"
  if health_ok; then
    local pid; pid="$(service_pid || echo "未知")"
    ok "服务运行中（PID ${pid}，端口 ${PORT}，数据库表 $(db_tables || echo '?') 张）"
    printf "    访问地址：%s\n" "$HOME_URL"
  else
    warn "服务未运行或健康检查失败"
    if [ -f "$APP_LOG" ]; then
      printf "    最近日志：\n"
      tail -5 "$APP_LOG" | sed 's/^/      /'
    fi
    printf "    启动命令：./start.sh\n"
  fi
}

run_start_flow() {
  load_env
  step "检查运行环境与项目结构";   check_runtime
  step "校验配置文件与端口配置";   check_config
  step "检查并启动 MySQL";        ensure_mysql
  step "检查并启动 Ollama（可选）"; ensure_ollama
  step "检查转写与转码组件（可选）"; check_optional
  step "检测端口 ${PORT} 占用";    ensure_port_free
  step "构建并启动服务";           build_if_needed && start_app
}

# ---------- 入口 ----------

cmd="${1:-start}"
# 兼容 zsh 未开启行内注释时，把 "# 注释文字" 当作参数传进来的情况
case "$cmd" in \#*) cmd=start ;; esac

printf "\n%s================================%s\n" "$C_BLUE" "$C_OFF"
printf " 会议智记 · 一键启动\n"
printf "%s================================%s\n" "$C_BLUE" "$C_OFF"

case "$cmd" in
  start)
    run_start_flow
    ;;
  restart)
    stop_app
    STEP=0
    run_start_flow
    ;;
  stop)
    stop_app
    ;;
  status)
    show_status
    ;;
  logs)
    tail -f "$APP_LOG"
    ;;
  *)
    echo "用法：$0 [start|stop|restart|status|logs]"
    exit 1
    ;;
esac
