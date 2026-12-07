#!/usr/bin/env bash
# 文档漂移检查：数字比对 + 过期表述扫描
# 用法：bash docs/ai-context/check-doc-drift.sh
# 退出码：0=全部通过；1=有 FAIL；2=环境/文件缺失
set -u

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT" || exit 2
FACTS="docs/ai-context/FACTS.md"

if [ ! -f "$FACTS" ]; then
  echo "缺少 $FACTS，无法检查" >&2
  exit 2
fi

fail=0
pass=0

expected() {
  awk -v key="$1" '
    /<!-- FACTS:CHECK:BEGIN -->/ { inblock=1; next }
    /<!-- FACTS:CHECK:END -->/   { inblock=0 }
    inblock && index($0, key"=") == 1 { sub(key"=", "", $0); print; exit }
  ' "$FACTS"
}

check() {
  key="$1"
  actual="$2"
  exp="$(expected "$key")"
  if [ -z "$exp" ]; then
    echo "FAIL  $key 未在 FACTS.md 定义"
    fail=$((fail + 1))
    return
  fi
  if [ "$exp" = "$actual" ]; then
    echo "PASS  $key = $actual"
    pass=$((pass + 1))
  else
    echo "FAIL  $key: FACTS=$exp / 实际=$actual"
    fail=$((fail + 1))
  fi
}

echo "== 1. 数字比对 =="

main_java=$(find backend/src/main/java -name '*.java' | wc -l | tr -d ' ')
test_classes=$(find backend/src/test/java -name '*Test.java' | wc -l | tr -d ' ')
test_cases=$(grep -r '@Test' backend/src/test/java 2>/dev/null | wc -l | tr -d ' ')
db_tables=$(grep -c 'CREATE TABLE' db/schema.sql | tr -d ' ')
controllers=$(grep -rlE '@RestController|@Controller' backend/src/main/java 2>/dev/null | wc -l | tr -d ' ')
method_mappings=$(grep -rhoE '@(Get|Post|Put|Delete|Patch)Mapping' backend/src/main/java 2>/dev/null | wc -l | tr -d ' ')
static_version=$(grep -oE '\?v=[0-9A-Za-z]+' backend/src/main/resources/static/app.html | head -1 | cut -d= -f2)
demo_upload_files=$(find backend/uploads -maxdepth 1 -type f -name 'demo_*' 2>/dev/null | wc -l | tr -d ' ')

check main_java_files "$main_java"
check test_classes "$test_classes"
check test_cases "$test_cases"
check db_tables "$db_tables"
check controllers "$controllers"
check method_mappings "$method_mappings"
check static_version "$static_version"
check demo_upload_files "$demo_upload_files"

echo
echo "== 2. 静态资源版本一致性 =="
v_app=$(grep -oE '\?v=[0-9A-Za-z]+' backend/src/main/resources/static/app.html | head -1 | cut -d= -f2)
v_demo=$(grep -oE '\?v=[0-9A-Za-z]+' backend/src/main/resources/static/demo.html | head -1 | cut -d= -f2)
v_index=$(grep -oE '\?v=[0-9A-Za-z]+' backend/src/main/resources/static/index.html | head -1 | cut -d= -f2)
if [ "$v_app" = "$v_demo" ] && [ "$v_app" = "$v_index" ]; then
  echo "PASS  app.html / demo.html / index.html 版本一致：$v_app"
  pass=$((pass + 1))
else
  echo "FAIL  版本不一致：app=$v_app demo=$v_demo index=$v_index"
  fail=$((fail + 1))
fi

echo
echo "== 3. 过期表述扫描 =="
STALE_RE='84 个用例|9 个测试类|11 张表|没有 `backend/src/test`|没有 backend/src/test|1719 行|摘要截 300 字|OrgController|OrgService|CANCELLED 允许负责人本人或 ADMIN / MANAGER|dd135e6|任意登录用户|工作区有大量未提交|115 个主源码|14 个测试类|118 个用例|16 个 MVC 注解类|64 个方法级映射|约 3975 行|16 个 Controller'
if hits=$(grep -rnE \
  --exclude='DOC_SYNC.md' \
  --exclude='check-doc-drift.sh' \
  --exclude-dir='evidence' \
  --exclude-dir='scripts' \
  --exclude-dir='reference' \
  --exclude-dir='design-templates' \
  "$STALE_RE" docs README.md 项目进度说明.md 2>/dev/null); then
  echo "$hits"
  hit_count=$(printf '%s\n' "$hits" | wc -l | tr -d ' ')
  echo "FAIL  发现 $hit_count 处过期表述（见上）"
  fail=$((fail + hit_count))
else
  echo "PASS  未发现已知过期表述"
  pass=$((pass + 1))
fi

echo
echo "== 4. 机器绝对路径扫描 =="
# 上下文文档与交接文档必须用相对仓库根的路径，否则换机即失效。
# 历史测试文档与证据已于 2026-12-07 移至仓库同级 ../JAVA会议纪要-归档/（D-035），不在扫描范围。
PATH_RE='/Users/[^ ]|C:\\Users\\|/home/[^ ]'
if path_hits=$(grep -rnE \
  --exclude='DOC_SYNC.md' \
  --exclude='check-doc-drift.sh' \
  "$PATH_RE" docs/ai-context README.md 项目进度说明.md 2>/dev/null); then
  echo "$path_hits"
  path_count=$(printf '%s\n' "$path_hits" | wc -l | tr -d ' ')
  echo "FAIL  发现 $path_count 处单机绝对路径（上下文文档应改用相对仓库根）"
  fail=$((fail + path_count))
else
  echo "PASS  上下文文档未出现单机绝对路径"
  pass=$((pass + 1))
fi

echo
echo "== 结果：PASS=$pass FAIL=$fail =="
if [ "$fail" -gt 0 ]; then
  echo "文档与代码仍不一致：请更新文档，或先更新 FACTS.md 的基准值。"
  exit 1
fi
echo "文档与代码一致。"
exit 0
