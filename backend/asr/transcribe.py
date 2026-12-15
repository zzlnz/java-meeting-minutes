#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""mlx-whisper 转写脚本，供 Java 通过 ProcessBuilder 调用。

用法: python transcribe.py <audio> <out.json> [model] [language] [initial_prompt]

设计说明：
1. 由 Java 端先把任意格式音频用 ffmpeg 转成 16kHz 单声道 wav，再传入本脚本；
2. 转写结果统一写成 JSON，Java 端按固定字段解析，脚本本身不依赖第三方 Web 框架；
3. condition_on_previous_text=False 是关键参数：关闭上文条件，避免 Whisper 在
   长音频结尾重复输出同一句话（幻觉循环）。
"""
import json
import sys
import time

import mlx_whisper


def main() -> int:
    # 参数校验：至少需要音频路径和输出 JSON 路径
    if len(sys.argv) < 3:
        print("usage: transcribe.py <audio> <out.json> [model] [language] [initial_prompt]", file=sys.stderr)
        return 2

    # 位置参数：音频、输出文件；可选参数：模型、语种、初始提示词（热词）
    audio, out = sys.argv[1], sys.argv[2]
    model = sys.argv[3] if len(sys.argv) > 3 and sys.argv[3] else "mlx-community/whisper-large-v3-turbo"
    raw_language = sys.argv[4].strip() if len(sys.argv) > 4 and sys.argv[4] else "zh"
    # auto 表示交给模型自动检测语种；其余值（zh/en/yue 等）直接透传
    language = None if raw_language.lower() == "auto" else raw_language
    # initial_prompt 中放参会人姓名、专业术语，提升专有名词识别率
    prompt = sys.argv[5] if len(sys.argv) > 5 and sys.argv[5] else None

    t0 = time.time()
    result = mlx_whisper.transcribe(
        audio,
        path_or_hf_repo=model,
        language=language,
        temperature=0.0,                        # 贪心解码，结果可复现
        initial_prompt=prompt,
        condition_on_previous_text=False,       # 关闭上文条件，抑制结尾重复幻觉
        verbose=False,
    )

    # 统一输出契约：text 全文 + segments 分句（含起止秒），供前端分句预览与时间轴对齐
    data = {
        "text": (result.get("text") or "").strip(),
        "language": result.get("language"),
        "duration": result.get("duration"),
        "elapsed": round(time.time() - t0, 2),
        "segments": [
            {"start": s.get("start"), "end": s.get("end"), "text": (s.get("text") or "").strip()}
            for s in result.get("segments", [])
        ],
    }
    with open(out, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)
    return 0


if __name__ == "__main__":
    sys.exit(main())
