#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
会议纪要 AI 全流程实测数据采集与报表生成脚本（纯 Python 3 标准库，零第三方依赖）。

功能：
1. 自动调用后端 REST API，按指定模式（cloud / local / hybrid）与样本集批量执行：
   切换 AI 引擎 -> 创建 [BENCH] 评测会议 -> 上传文件 -> 触发解析 -> 轮询直至完成 -> 采集耗时、纪要与待办指标。
2. 退出或 Ctrl+C 中断时自动恢复你原来的 AI 引擎设置（~/.meeting-ai/llm-config.json）。
3. 实时增量写入 JSONL，并生成：
   - UTF-8 BOM CSV（Excel 可直接双击打开）
   - 答辩可用 Markdown 实测对比表（表 1 端到端速度对比 + 表 2 质量与置信度统计 + 待办抽查附录）

常用示例：
  python scripts/benchmark/run_benchmark.py --list
  python scripts/benchmark/run_benchmark.py --preflight --modes cloud,local
  python scripts/benchmark/run_benchmark.py --suite quick --modes cloud
  python scripts/benchmark/run_benchmark.py --suite all --modes cloud,local
  python scripts/benchmark/run_benchmark.py --cases text1,3m_zh,10m_en,20m_zh --modes cloud,local
"""

from __future__ import annotations

import argparse
import csv
import datetime as dt
import json
import mimetypes
import os
import signal
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from dataclasses import dataclass
from pathlib import Path
from typing import Any


PROJECT_ROOT = Path(__file__).resolve().parents[2]
RESULTS_DIR = Path(__file__).resolve().parent / "results"
PARTICIPANT_IDS = [2, 3, 4, 5, 6]  # 张三、李四、王五、赵敏、刘洋（见 db/seed.sql）
DEFAULT_START_TIME = "2026-12-09 15:00:00"
BENCH_PREFIX = "[BENCH]"


@dataclass(frozen=True)
class SampleCase:
    case_id: str
    label: str
    rel_path: str
    category: str          # TEXT | AUDIO
    lang: str              # zh | yue | en
    lang_label: str
    density: str
    duration_sec: float    # 音频精确时长（秒），纯文本为 0
    cloud_asr: str         # 推荐云端 ASR 引擎
    local_asr: str         # 推荐本地 ASR 引擎
    gold_topics: int
    gold_decisions: int
    gold_todos: int
    gold_todos_note: str = ""


ALL_CASES: list[SampleCase] = [
    SampleCase(
        case_id="text1",
        label="纯文本笔记1（社群运营）",
        rel_path="test-audio/会议笔记1.md",
        category="TEXT",
        lang="zh",
        lang_label="普通话",
        density="中密度",
        duration_sec=0.0,
        cloud_asr="16k_zh",
        local_asr="local_zh",
        gold_topics=3,
        gold_decisions=3,
        gold_todos=10,
        gold_todos_note="5人各2项（可合并为5~10条）",
    ),
    SampleCase(
        case_id="text2",
        label="纯文本笔记2（办公流程）",
        rel_path="test-audio/会议笔记2.md",
        category="TEXT",
        lang="zh",
        lang_label="普通话",
        density="中密度",
        duration_sec=0.0,
        cloud_asr="16k_zh",
        local_asr="local_zh",
        gold_topics=4,
        gold_decisions=3,
        gold_todos=10,
        gold_todos_note="5人各2项（可合并为5~10条）",
    ),
    SampleCase(
        case_id="3m_zh",
        label="3分钟_低密度_普通话",
        rel_path="test-audio/3分钟_低密度_普通话_Xiaoxiao.mp3",
        category="AUDIO",
        lang="zh",
        lang_label="普通话",
        density="低密度",
        duration_sec=173.38,
        cloud_asr="16k_zh",
        local_asr="local_zh",
        gold_topics=1,
        gold_decisions=1,
        gold_todos=2,
    ),
    SampleCase(
        case_id="3m_yue",
        label="3分钟_低密度_粤语",
        rel_path="test-audio/3分钟_低密度_粤语_HiuGaai.mp3",
        category="AUDIO",
        lang="yue",
        lang_label="粤语",
        density="低密度",
        duration_sec=189.15,
        cloud_asr="16k_ca",
        local_asr="local_yue",
        gold_topics=1,
        gold_decisions=1,
        gold_todos=2,
    ),
    SampleCase(
        case_id="3m_en",
        label="3分钟_低密度_英语",
        rel_path="test-audio/3分钟_低密度_英语_Jenny.mp3",
        category="AUDIO",
        lang="en",
        lang_label="英语",
        density="低密度",
        duration_sec=192.16,
        cloud_asr="16k_en",
        local_asr="local_en",
        gold_topics=1,
        gold_decisions=1,
        gold_todos=2,
    ),
    SampleCase(
        case_id="5m_zh_low",
        label="5分钟_低密度_普通话",
        rel_path="test-audio/5分钟_低密度_普通话_Xiaoyi.mp3",
        category="AUDIO",
        lang="zh",
        lang_label="普通话",
        density="低密度",
        duration_sec=314.41,
        cloud_asr="16k_zh",
        local_asr="local_zh",
        gold_topics=1,
        gold_decisions=1,
        gold_todos=2,
    ),
    SampleCase(
        case_id="5m_zh_mid",
        label="5分钟_中密度_普通话",
        rel_path="test-audio/5分钟_中密度_普通话_Yunyang.mp3",
        category="AUDIO",
        lang="zh",
        lang_label="普通话",
        density="中密度",
        duration_sec=308.82,
        cloud_asr="16k_zh",
        local_asr="local_zh",
        gold_topics=3,
        gold_decisions=2,
        gold_todos=4,
    ),
    SampleCase(
        case_id="10m_zh",
        label="10分钟_中密度_普通话",
        rel_path="test-audio/10分钟_中密度_普通话_Yunjian.mp3",
        category="AUDIO",
        lang="zh",
        lang_label="普通话",
        density="中密度",
        duration_sec=614.30,
        cloud_asr="16k_zh",
        local_asr="local_zh",
        gold_topics=3,
        gold_decisions=3,
        gold_todos=5,
    ),
    SampleCase(
        case_id="10m_en",
        label="10分钟_中密度_英语",
        rel_path="test-audio/10分钟_中密度_英语_Guy.mp3",
        category="AUDIO",
        lang="en",
        lang_label="英语",
        density="中密度",
        duration_sec=620.14,
        cloud_asr="16k_en",
        local_asr="local_en",
        gold_topics=3,
        gold_decisions=3,
        gold_todos=5,
    ),
    SampleCase(
        case_id="20m_zh",
        label="20分钟_高密度_普通话",
        rel_path="test-audio/20分钟_高密度_普通话_Yunxi.mp3",
        category="AUDIO",
        lang="zh",
        lang_label="普通话",
        density="高密度",
        duration_sec=1187.93,
        cloud_asr="16k_zh",
        local_asr="local_zh",
        gold_topics=5,
        gold_decisions=5,
        gold_todos=9,
        gold_todos_note="9项子交付（浓缩后5~9条）",
    ),
    SampleCase(
        case_id="20m_yue",
        label="20分钟_中密度_粤语",
        rel_path="test-audio/20分钟_中密度_粤语_WanLung.mp3",
        category="AUDIO",
        lang="yue",
        lang_label="粤语",
        density="中密度",
        duration_sec=1252.86,
        cloud_asr="16k_ca",
        local_asr="local_yue",
        gold_topics=4,
        gold_decisions=3,
        gold_todos=5,
    ),
]

CASE_MAP: dict[str, SampleCase] = {c.case_id: c for c in ALL_CASES}

SUITES: dict[str, list[str]] = {
    "quick": ["text1", "3m_zh", "3m_yue", "3m_en"],
    "core": ["text1", "3m_zh", "3m_yue", "3m_en", "5m_zh_mid", "10m_zh", "10m_en", "20m_zh", "20m_yue"],
    "all": [c.case_id for c in ALL_CASES],
}

MODE_SPECS: dict[str, dict[str, str]] = {
    "cloud": {"label": "云端全链路", "llm": "cloud", "asr_side": "cloud"},
    "local": {"label": "本地全链路", "llm": "ollama", "asr_side": "local"},
    "hybrid_cloud_asr": {"label": "混合(云ASR+本地LLM)", "llm": "ollama", "asr_side": "cloud"},
    "hybrid_local_asr": {"label": "混合(本地ASR+云LLM)", "llm": "cloud", "asr_side": "local"},
}


class ApiClient:
    def __init__(self, base_url: str, operator_id: int, timeout: int = 120):
        self.base_url = base_url.rstrip("/")
        self.operator_id = operator_id
        self.timeout = timeout

    def request_json(
        self,
        method: str,
        path: str,
        params: dict[str, Any] | None = None,
        json_body: Any | None = None,
        timeout: int | None = None,
    ) -> Any:
        url = self.base_url + path
        if params:
            query = urllib.parse.urlencode({k: v for k, v in params.items() if v is not None})
            url = f"{url}?{query}"
        headers = {
            "Accept": "application/json",
            "X-Operator-Id": str(self.operator_id),
        }
        data: bytes | None = None
        if json_body is not None:
            data = json.dumps(json_body, ensure_ascii=False).encode("utf-8")
            headers["Content-Type"] = "application/json; charset=utf-8"

        req = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=timeout or self.timeout) as resp:
                raw = resp.read().decode("utf-8")
        except urllib.error.HTTPError as e:
            err_body = e.read().decode("utf-8", errors="replace")
            raise RuntimeError(f"HTTP {e.code} {method} {path}: {err_body}") from e
        except urllib.error.URLError as e:
            raise RuntimeError(f"无法连接后端 {url}: {e.reason}") from e

        payload = json.loads(raw) if raw else {}
        if isinstance(payload, dict) and payload.get("code") not in (None, 0):
            raise RuntimeError(f"API 报错 ({payload.get('code')}): {payload.get('message')}")
        return payload.get("data") if isinstance(payload, dict) else payload

    def upload_file(self, meeting_id: int, file_path: Path) -> list[int]:
        boundary = f"----BenchBoundary{uuid.uuid4().hex}"
        mime = mimetypes.guess_type(file_path.name)[0] or "application/octet-stream"
        file_bytes = file_path.read_bytes()

        parts = [
            f"--{boundary}\r\n".encode("utf-8"),
            (
                f'Content-Disposition: form-data; name="files"; '
                f'filename="{file_path.name}"\r\n'
            ).encode("utf-8"),
            f"Content-Type: {mime}\r\n\r\n".encode("utf-8"),
            file_bytes,
            f"\r\n--{boundary}--\r\n".encode("utf-8"),
        ]
        body = b"".join(parts)

        query = urllib.parse.urlencode(
            {"meetingId": meeting_id, "uploadedBy": self.operator_id, "force": "true"}
        )
        url = f"{self.base_url}/api/file/upload?{query}"
        req = urllib.request.Request(
            url,
            data=body,
            method="POST",
            headers={
                "Content-Type": f"multipart/form-data; boundary={boundary}",
                "Content-Length": str(len(body)),
                "X-Operator-Id": str(self.operator_id),
            },
        )
        try:
            with urllib.request.urlopen(req, timeout=max(self.timeout, 180)) as resp:
                raw = resp.read().decode("utf-8")
        except urllib.error.HTTPError as e:
            err_body = e.read().decode("utf-8", errors="replace")
            raise RuntimeError(f"上传失败 HTTP {e.code}: {err_body}") from e

        payload = json.loads(raw)
        if payload.get("code") != 0:
            raise RuntimeError(f"上传失败: {payload.get('message')}")
        return payload["data"]["ids"]


def safe_json_list_len(raw: Any) -> int:
    if isinstance(raw, list):
        return len(raw)
    if isinstance(raw, str) and raw.strip():
        try:
            parsed = json.loads(raw)
            return len(parsed) if isinstance(parsed, list) else 0
        except Exception:
            return 0
    return 0


def format_sec(ms: int | float | None) -> str:
    if ms is None:
        return "—"
    return f"{ms / 1000.0:.2f}s"


def format_duration(sec: float) -> str:
    if sec <= 0:
        return "文本"
    m = int(sec // 60)
    s = sec - m * 60
    return f"{m:02d}:{s:05.2f}"


def configure_mode(
    client: ApiClient,
    mode: str,
    case: SampleCase,
    cloud_asr_override: str | None = None,
) -> dict[str, Any]:
    spec = MODE_SPECS[mode]
    if spec["asr_side"] == "cloud":
        asr_engine = cloud_asr_override or case.cloud_asr
    else:
        asr_engine = case.local_asr

    form = {
        "provider": spec["llm"],
        "asrEngineType": asr_engine,
    }
    return client.request_json(
        "PUT",
        "/api/ai/settings",
        params={"operatorId": client.operator_id},
        json_body=form,
    )


def restore_settings(client: ApiClient, snapshot: dict[str, Any] | None) -> None:
    if not snapshot:
        return
    form = {
        "provider": snapshot.get("provider"),
        "localBaseUrl": snapshot.get("localBaseUrl"),
        "localModel": snapshot.get("localModel"),
        "cloudBaseUrl": snapshot.get("cloudBaseUrl"),
        "cloudModel": snapshot.get("cloudModel"),
        "jsonMode": snapshot.get("jsonMode"),
        "asrEngineType": snapshot.get("asrEngineType"),
    }
    try:
        client.request_json(
            "PUT",
            "/api/ai/settings",
            params={"operatorId": client.operator_id},
            json_body=form,
        )
        print(
            f"[restore] 已恢复原 AI 配置: provider={snapshot.get('provider')}, "
            f"asrEngineType={snapshot.get('asrEngineType')}"
        )
    except Exception as e:
        print(f"[warn] 恢复原 AI 配置失败，请手动检查设置页: {e}", file=sys.stderr)


def run_preflight(client: ApiClient, modes: list[str], cloud_asr_override: str | None) -> bool:
    print("== 1. 检查后端状态 (/api/ai/status) ==")
    status = client.request_json("GET", "/api/ai/status")
    print(json.dumps(status, ensure_ascii=False, indent=2))
    settings = client.request_json("GET", "/api/ai/settings")
    print("\n== 2. 当前已保存配置 (/api/ai/settings) ==")
    print(json.dumps(settings, ensure_ascii=False, indent=2))

    ok = True
    checked: set[tuple[str, str]] = set()
    print("\n== 3. 连通性探测 (/api/ai/settings/test) ==")
    for mode in modes:
        spec = MODE_SPECS[mode]
        asr_engine = (cloud_asr_override or "16k_zh") if spec["asr_side"] == "cloud" else "local_zh"
        key = (spec["llm"], asr_engine)
        if key in checked:
            continue
        checked.add(key)
        print(f"-> 测试 mode={mode} (llm={spec['llm']}, asr={asr_engine}) ...")
        try:
            res = client.request_json(
                "POST",
                "/api/ai/settings/test",
                params={"operatorId": client.operator_id},
                json_body={"provider": spec["llm"], "asrEngineType": asr_engine},
                timeout=90,
            )
            llm_ok = bool(res.get("success"))
            asr_res = res.get("asr") or {}
            asr_ok = bool(asr_res.get("success"))
            print(
                f"   LLM: {'OK' if llm_ok else 'FAIL'} "
                f"({res.get('model')}, {res.get('latencyMs')}ms) - {res.get('message')}"
            )
            print(
                f"   ASR: {'OK' if asr_ok else 'FAIL'} "
                f"({asr_res.get('label')}, {asr_res.get('latencyMs')}ms) - {asr_res.get('message')}"
            )
            if not (llm_ok and asr_ok):
                ok = False
        except Exception as e:
            print(f"   FAIL: {e}")
            ok = False
    return ok


def run_one_case(
    client: ApiClient,
    run_id: str,
    mode: str,
    case: SampleCase,
    poll_interval: float,
    task_timeout: int,
    cloud_asr_override: str | None,
) -> dict[str, Any]:
    file_path = PROJECT_ROOT / case.rel_path
    if not file_path.is_file():
        raise FileNotFoundError(f"测试文件不存在: {file_path}")

    file_size_bytes = file_path.stat().st_size
    file_size_mb = round(file_size_bytes / (1024 * 1024), 2)

    settings_after = configure_mode(client, mode, case, cloud_asr_override)
    status_now = client.request_json("GET", "/api/ai/status")

    title = f"{BENCH_PREFIX}[{mode}][{run_id}] {case.label}"
    meeting_id = client.request_json(
        "POST",
        "/api/meeting",
        params={"organizerId": client.operator_id},
        json_body={
            "title": title,
            "deptId": 2,
            "organizerId": client.operator_id,
            "startTime": DEFAULT_START_TIME,
            "templateType": "GENERAL",
            "participantIds": PARTICIPANT_IDS,
        },
    )

    file_ids = client.upload_file(meeting_id, file_path)
    file_id = file_ids[0]

    wall_t0 = time.monotonic()
    task = client.request_json(
        "POST",
        f"/api/file/{file_id}/parse",
        params={"operatorId": client.operator_id},
    )
    task_no = task["taskNo"]
    print(
        f"  [start] mode={mode} case={case.case_id} meetingId={meeting_id} "
        f"fileId={file_id} taskNo={task_no} "
        f"llm={status_now.get('model')} asr={status_now.get('asrLabel')}"
    )

    last_stage = None
    deadline = time.monotonic() + task_timeout
    final_task = task
    while True:
        final_task = client.request_json("GET", f"/api/ai/task/{task_no}")
        st = final_task.get("status")
        stage_mark = f"{st}/{final_task.get('stage')}/{final_task.get('progress')}%"
        if stage_mark != last_stage:
            elapsed = time.monotonic() - wall_t0
            print(f"    [{elapsed:6.1f}s] {stage_mark}")
            last_stage = stage_mark
        if st in ("SUCCESS", "PARTIAL_SUCCESS", "FAILED", "CANCELLED"):
            break
        if time.monotonic() > deadline:
            try:
                client.request_json(
                    "POST",
                    f"/api/ai/task/{task_no}/cancel",
                    params={"operatorId": client.operator_id},
                )
            except Exception:
                pass
            raise TimeoutError(f"任务超时（>{task_timeout}s）: taskNo={task_no}")
        time.sleep(poll_interval)

    wall_ms = int((time.monotonic() - wall_t0) * 1000)

    minutes: dict[str, Any] | None = None
    todos: list[dict[str, Any]] = []
    if final_task.get("status") in ("SUCCESS", "PARTIAL_SUCCESS"):
        try:
            minutes = client.request_json("GET", f"/api/minutes/meeting/{meeting_id}/latest")
        except Exception:
            minutes = None
        try:
            todo_page = client.request_json(
                "GET",
                "/api/todo/page",
                params={"meetingId": meeting_id, "size": 100, "viewerId": client.operator_id},
            )
            todos = (todo_page or {}).get("records") or []
        except Exception:
            todos = []

    asr_ms = final_task.get("asrCostMs")
    llm_ms = final_task.get("llmCostMs")
    total_ms = final_task.get("costMs") or wall_ms
    rtf = (
        round((asr_ms / 1000.0) / case.duration_sec, 4)
        if case.duration_sec > 0 and isinstance(asr_ms, (int, float)) and asr_ms > 0
        else None
    )

    topics_cnt = safe_json_list_len(minutes.get("topics")) if minutes else 0
    decisions_cnt = safe_json_list_len(minutes.get("decisions")) if minutes else 0
    gaps_cnt = safe_json_list_len(minutes.get("gaps")) if minutes else 0

    ai_todos = [t for t in todos if t.get("source") == "AI"] or todos
    todo_cnt = len(ai_todos)
    assigned_cnt = sum(1 for t in ai_todos if t.get("assigneeId") is not None)
    due_cnt = sum(1 for t in ai_todos if t.get("dueTime"))
    quote_cnt = sum(1 for t in ai_todos if (t.get("sourceQuote") or "").strip())
    need_review_cnt = sum(1 for t in ai_todos if t.get("needReview") == 1)
    confs = [float(t["confidence"]) for t in ai_todos if t.get("confidence") is not None]
    avg_conf = round(sum(confs) / len(confs), 3) if confs else None
    min_conf = round(min(confs), 2) if confs else None
    max_conf = round(max(confs), 2) if confs else None
    capped_cnt = sum(1 for c in confs if c <= 0.50)

    record = {
        "run_id": run_id,
        "timestamp": dt.datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
        "mode": mode,
        "mode_label": MODE_SPECS[mode]["label"],
        "case_id": case.case_id,
        "label": case.label,
        "file_name": file_path.name,
        "category": case.category,
        "lang": case.lang,
        "lang_label": case.lang_label,
        "density": case.density,
        "duration_sec": case.duration_sec,
        "file_size_mb": file_size_mb,
        "meeting_id": meeting_id,
        "file_id": file_id,
        "task_no": task_no,
        "status": final_task.get("status"),
        "error_msg": final_task.get("errorMsg"),
        "configured_asr": settings_after.get("asrEngineType"),
        "actual_asr_model": final_task.get("asrModel") or ("跳过(纯文本)" if case.category == "TEXT" else status_now.get("asrLabel")),
        "actual_llm_model": final_task.get("model") or status_now.get("model"),
        "asr_cost_ms": asr_ms,
        "llm_cost_ms": llm_ms,
        "total_cost_ms": total_ms,
        "wall_ms": wall_ms,
        "rtf": rtf,
        "topics_cnt": topics_cnt,
        "gold_topics": case.gold_topics,
        "decisions_cnt": decisions_cnt,
        "gold_decisions": case.gold_decisions,
        "todos_cnt": todo_cnt,
        "gold_todos": case.gold_todos,
        "assigned_cnt": assigned_cnt,
        "due_resolved_cnt": due_cnt,
        "quote_cnt": quote_cnt,
        "need_review_cnt": need_review_cnt,
        "capped_050_cnt": capped_cnt,
        "avg_confidence": avg_conf,
        "min_confidence": min_conf,
        "max_confidence": max_conf,
        "gaps_cnt": gaps_cnt,
        "todos_detail": [
            {
                "assignee": t.get("assigneeName") or "(待指派)",
                "due_time": t.get("dueTime") or "(待定)",
                "confidence": t.get("confidence"),
                "need_review": t.get("needReview"),
                "content": t.get("content"),
                "quote": t.get("sourceQuote"),
            }
            for t in ai_todos
        ],
    }

    print(
        f"  [done]  status={record['status']} asr={format_sec(asr_ms)} "
        f"llm={format_sec(llm_ms)} total={format_sec(total_ms)} rtf={rtf} "
        f"topics={topics_cnt}/{case.gold_topics} decisions={decisions_cnt}/{case.gold_decisions} "
        f"todos={todo_cnt}/{case.gold_todos} avgConf={avg_conf}"
    )
    return record


def write_csv(records: list[dict[str, Any]], csv_path: Path) -> None:
    cols = [
        "run_id", "timestamp", "mode", "mode_label", "case_id", "label", "file_name",
        "category", "lang_label", "density", "duration_sec", "file_size_mb",
        "meeting_id", "task_no", "status", "actual_asr_model", "actual_llm_model",
        "asr_cost_ms", "rtf", "llm_cost_ms", "total_cost_ms", "wall_ms",
        "topics_cnt", "gold_topics", "decisions_cnt", "gold_decisions",
        "todos_cnt", "gold_todos", "assigned_cnt", "due_resolved_cnt",
        "quote_cnt", "need_review_cnt", "capped_050_cnt",
        "avg_confidence", "min_confidence", "max_confidence", "gaps_cnt", "error_msg",
    ]
    with csv_path.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=cols, extrasaction="ignore")
        writer.writeheader()
        for r in records:
            writer.writerow(r)


def write_markdown_report(records: list[dict[str, Any]], md_path: Path) -> None:
    lines: list[str] = []
    now = dt.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    lines.append("# AI 会议纪要全流程实测对比报告\n")
    lines.append(f"- 生成时间：{now}")
    lines.append(f"- 样本记录数：{len(records)} 条（按 `[BENCH]` 前缀落库，可直接用于 SQL 复核）\n")

    # 表 1：端到端速度对比表
    lines.append("## 一、端到端速度实测表（云端 vs 本地）\n")
    lines.append(
        "| 样本 | 语种/密度 | 时长 / 大小 | 模式 | ASR 引擎 | LLM 模型 | ASR 耗时 | RTF | LLM 耗时 | 总耗时 | 状态 |"
    )
    lines.append("| --- | --- | --- | --- | --- | --- | ---: | ---: | ---: | ---: | --- |")
    for r in records:
        dur_size = f"{format_duration(r['duration_sec'])} / {r['file_size_mb']:.2f}MB"
        rtf_str = f"{r['rtf']:.3f}" if r.get("rtf") is not None else "—"
        asr_str = "0.00s（跳过）" if r["category"] == "TEXT" else format_sec(r.get("asr_cost_ms"))
        lines.append(
            f"| {r['label']} | {r['lang_label']} / {r['density']} | {dur_size} | "
            f"{r['mode_label']} | {r.get('actual_asr_model') or '—'} | {r.get('actual_llm_model') or '—'} | "
            f"{asr_str} | {rtf_str} | {format_sec(r.get('llm_cost_ms'))} | "
            f"**{format_sec(r.get('total_cost_ms'))}** | {r.get('status')} |"
        )

    # 表 1.5：云端 vs 本地同样本加速比汇总（当两模式都存在时自动生成）
    by_case_mode: dict[tuple[str, str], dict[str, Any]] = {}
    for r in records:
        if r.get("status") in ("SUCCESS", "PARTIAL_SUCCESS"):
            by_case_mode[(r["case_id"], r["mode"])] = r

    paired_ids = [
        c.case_id for c in ALL_CASES
        if (c.case_id, "cloud") in by_case_mode and (c.case_id, "local") in by_case_mode
    ]
    if paired_ids:
        lines.append("\n### 同样本云端 vs 本地加速比汇总\n")
        lines.append(
            "| 样本 | 云端 ASR | 本地 ASR | ASR 加速比 | 云端 LLM | 本地 LLM | 云端总耗时 | 本地总耗时 | 端到端加速比 |"
        )
        lines.append("| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |")
        for cid in paired_ids:
            rc = by_case_mode[(cid, "cloud")]
            rl = by_case_mode[(cid, "local")]
            asr_sp = (
                f"{rl['asr_cost_ms'] / rc['asr_cost_ms']:.2f}x"
                if rc.get("asr_cost_ms") and rl.get("asr_cost_ms")
                else "—"
            )
            tot_sp = (
                f"**{rl['total_cost_ms'] / rc['total_cost_ms']:.2f}x**"
                if rc.get("total_cost_ms") and rl.get("total_cost_ms")
                else "—"
            )
            lines.append(
                f"| {rc['label']} | {format_sec(rc.get('asr_cost_ms'))} | {format_sec(rl.get('asr_cost_ms'))} | "
                f"{asr_sp} | {format_sec(rc.get('llm_cost_ms'))} | {format_sec(rl.get('llm_cost_ms'))} | "
                f"{format_sec(rc.get('total_cost_ms'))} | {format_sec(rl.get('total_cost_ms'))} | {tot_sp} |"
            )

    # 表 2：质量、对齐与置信度统计表
    lines.append("\n## 二、结构化质量、多语种对齐与置信度统计表\n")
    lines.append(
        "| 样本 | 模式 | 议题(实/标) | 决策(实/标) | 待办(实/标) | 负责人对齐 | 日期解析 | 原文依据 | 封顶≤0.50 | 平均置信度 |"
    )
    lines.append("| --- | --- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | ---: |")
    for r in records:
        tcnt = r.get("todos_cnt") or 0
        avg_c = f"{r['avg_confidence']:.2f}" if r.get("avg_confidence") is not None else "—"
        lines.append(
            f"| {r['label']} | {r['mode_label']} | "
            f"{r['topics_cnt']}/{r['gold_topics']} | {r['decisions_cnt']}/{r['gold_decisions']} | "
            f"{tcnt}/{r['gold_todos']} | {r['assigned_cnt']}/{tcnt} | "
            f"{r['due_resolved_cnt']}/{tcnt} | {r['quote_cnt']}/{tcnt} | "
            f"{r['capped_050_cnt']} | {avg_c} |"
        )

    # 附录：待办抽查明细（便于对照 test-audio/README.md 黄金标准检查干扰项）
    lines.append("\n## 三、抽取待办明细（核查干扰项与日期/人名对齐用）\n")
    for r in records:
        lines.append(f"### {r['label']} — {r['mode_label']}（taskNo: `{r['task_no']}`）\n")
        if r.get("status") not in ("SUCCESS", "PARTIAL_SUCCESS"):
            lines.append(f"- 状态：`{r.get('status')}`，错误：`{r.get('error_msg')}`\n")
            continue
        details = r.get("todos_detail") or []
        if not details:
            lines.append("- 未抽取到待办。\n")
            continue
        for idx, td in enumerate(details, 1):
            lines.append(
                f"{idx}. **{td['assignee']}**（截止：`{td['due_time']}`，置信度：`{td['confidence']}`）："
                f"{td['content']}  \n   > 原文依据：{td['quote'] or '（无）'}"
            )
        lines.append("")

    md_path.write_text("\n".join(lines), encoding="utf-8")


def parse_args() -> argparse.Namespace:
    p = argparse.ArgumentParser(description="会议纪要 AI 全流程实测数据采集脚本")
    p.add_argument("--base-url", default="http://localhost:8080", help="后端地址，默认 http://localhost:8080")
    p.add_argument("--operator-id", type=int, default=1, help="管理员操作人 ID，默认 1（陈志强 ADMIN）")
    p.add_argument("--suite", choices=list(SUITES.keys()), default="quick", help="预设样本集：quick / core / all")
    p.add_argument("--cases", default="", help="自定义样本 ID（逗号分隔），覆盖 --suite")
    p.add_argument(
        "--modes",
        default="cloud",
        help="执行模式（逗号分隔）：cloud,local,hybrid_cloud_asr,hybrid_local_asr，默认 cloud",
    )
    p.add_argument(
        "--cloud-asr-override",
        default="",
        help="可选：强制指定云端 ASR 引擎（如 16k_zh-PY），默认按语种自动路由 16k_zh/16k_ca/16k_en",
    )
    p.add_argument("--poll-interval", type=float, default=2.0, help="任务轮询间隔秒数，默认 2.0")
    p.add_argument("--task-timeout", type=int, default=900, help="单个任务超时秒数，默认 900")
    p.add_argument("--list", action="store_true", help="列出全部内置测试样本并退出")
    p.add_argument("--preflight", action="store_true", help="仅做后端与 AI 引擎连通性预检")
    p.add_argument("--dry-run", action="store_true", help="仅打印执行计划，不发起真实任务")
    p.add_argument("--render-only", default="", help="根据已有 JSONL 文件重新生成 CSV 和 Markdown 报告")
    return p.parse_args()


def main() -> int:
    args = parse_args()

    if args.list:
        print(f"{'ID':<12} {'类型':<6} {'语种':<6} {'密度':<6} {'时长':<10} {'云ASR':<8} {'本地ASR':<10} {'金标(议/决/办)':<14} 文件")
        print("-" * 105)
        for c in ALL_CASES:
            gold = f"{c.gold_topics}/{c.gold_decisions}/{c.gold_todos}"
            print(
                f"{c.case_id:<12} {c.category:<6} {c.lang_label:<6} {c.density:<6} "
                f"{format_duration(c.duration_sec):<10} {c.cloud_asr:<8} {c.local_asr:<10} "
                f"{gold:<14} {c.rel_path}"
            )
        print("\n预设套件：")
        for k, v in SUITES.items():
            print(f"  --suite {k:<6} -> {', '.join(v)}")
        return 0

    if args.render_only:
        src = Path(args.render_only)
        if not src.is_file():
            print(f"找不到 JSONL 文件: {src}", file=sys.stderr)
            return 2
        records = [json.loads(line) for line in src.read_text(encoding="utf-8").splitlines() if line.strip()]
        csv_path = src.with_suffix(".csv")
        md_path = src.with_name(src.stem + "_report.md")
        write_csv(records, csv_path)
        write_markdown_report(records, md_path)
        print(f"已重新生成：\n  - {csv_path}\n  - {md_path}")
        return 0

    modes = [m.strip() for m in args.modes.split(",") if m.strip()]
    for m in modes:
        if m not in MODE_SPECS:
            print(f"不支持的模式: {m}，可选: {', '.join(MODE_SPECS.keys())}", file=sys.stderr)
            return 2

    case_ids = [c.strip() for c in args.cases.split(",") if c.strip()] if args.cases else SUITES[args.suite]
    cases: list[SampleCase] = []
    for cid in case_ids:
        if cid not in CASE_MAP:
            print(f"未知样本 ID: {cid}，请用 --list 查看", file=sys.stderr)
            return 2
        cases.append(CASE_MAP[cid])

    cloud_asr_override = args.cloud_asr_override.strip() or None
    client = ApiClient(args.base_url, args.operator_id)

    if args.preflight:
        ok = run_preflight(client, modes, cloud_asr_override)
        return 0 if ok else 1

    if args.dry_run:
        print("== 执行计划（dry-run）==")
        idx = 0
        for mode in modes:
            for c in cases:
                idx += 1
                asr = (cloud_asr_override or c.cloud_asr) if MODE_SPECS[mode]["asr_side"] == "cloud" else c.local_asr
                print(
                    f"{idx:2d}. [{mode}] {c.case_id:<10} ({c.label}) | "
                    f"llm={MODE_SPECS[mode]['llm']} asr={asr} | file={c.rel_path}"
                )
        return 0

    RESULTS_DIR.mkdir(parents=True, exist_ok=True)
    run_id = dt.datetime.now().strftime("%Y%m%d_%H%M%S")
    jsonl_path = RESULTS_DIR / f"bench_{run_id}.jsonl"
    csv_path = RESULTS_DIR / f"bench_{run_id}.csv"
    md_path = RESULTS_DIR / f"bench_{run_id}_report.md"

    original_settings: dict[str, Any] | None = None
    interrupted = False

    def handle_sigint(_signum: int, _frame: Any) -> None:
        nonlocal interrupted
        interrupted = True
        print("\n[interrupt] 收到中断信号，正在保存已完成数据并恢复原 AI 设置...")
        raise KeyboardInterrupt

    signal.signal(signal.SIGINT, handle_sigint)

    records: list[dict[str, Any]] = []
    try:
        original_settings = client.request_json("GET", "/api/ai/settings")
        print(
            f"[init] 已快照原 AI 配置: provider={original_settings.get('provider')}, "
            f"asrEngineType={original_settings.get('asrEngineType')}"
        )
        print(f"[init] 本次评测 run_id={run_id}，模式={modes}，样本数={len(cases)}，共 {len(modes) * len(cases)} 次任务\n")

        step = 0
        total_steps = len(modes) * len(cases)
        for mode in modes:
            for case in cases:
                step += 1
                print(f"[{step}/{total_steps}] 运行 {mode} × {case.case_id} ({case.label})")
                try:
                    rec = run_one_case(
                        client=client,
                        run_id=run_id,
                        mode=mode,
                        case=case,
                        poll_interval=args.poll_interval,
                        task_timeout=args.task_timeout,
                        cloud_asr_override=cloud_asr_override,
                    )
                except KeyboardInterrupt:
                    raise
                except Exception as e:
                    print(f"  [error] 本条样本失败: {e}", file=sys.stderr)
                    rec = {
                        "run_id": run_id,
                        "timestamp": dt.datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
                        "mode": mode,
                        "mode_label": MODE_SPECS[mode]["label"],
                        "case_id": case.case_id,
                        "label": case.label,
                        "file_name": Path(case.rel_path).name,
                        "category": case.category,
                        "lang": case.lang,
                        "lang_label": case.lang_label,
                        "density": case.density,
                        "duration_sec": case.duration_sec,
                        "file_size_mb": round((PROJECT_ROOT / case.rel_path).stat().st_size / (1024 * 1024), 2)
                        if (PROJECT_ROOT / case.rel_path).is_file() else 0.0,
                        "meeting_id": None,
                        "file_id": None,
                        "task_no": None,
                        "status": "ERROR",
                        "error_msg": str(e),
                        "actual_asr_model": None,
                        "actual_llm_model": None,
                        "asr_cost_ms": None,
                        "llm_cost_ms": None,
                        "total_cost_ms": None,
                        "wall_ms": None,
                        "rtf": None,
                        "topics_cnt": 0,
                        "gold_topics": case.gold_topics,
                        "decisions_cnt": 0,
                        "gold_decisions": case.gold_decisions,
                        "todos_cnt": 0,
                        "gold_todos": case.gold_todos,
                        "assigned_cnt": 0,
                        "due_resolved_cnt": 0,
                        "quote_cnt": 0,
                        "need_review_cnt": 0,
                        "capped_050_cnt": 0,
                        "avg_confidence": None,
                        "min_confidence": None,
                        "max_confidence": None,
                        "gaps_cnt": 0,
                        "todos_detail": [],
                    }

                records.append(rec)
                with jsonl_path.open("a", encoding="utf-8") as f:
                    f.write(json.dumps(rec, ensure_ascii=False) + "\n")
                write_csv(records, csv_path)
                write_markdown_report(records, md_path)
    except KeyboardInterrupt:
        pass
    finally:
        restore_settings(client, original_settings)

    if records:
        print("\n== 评测产出文件 ==")
        print(f"  JSONL 明细 : {jsonl_path}")
        print(f"  CSV 表格   : {csv_path}")
        print(f"  Markdown表 : {md_path}")
    return 130 if interrupted else 0


if __name__ == "__main__":
    sys.exit(main())
