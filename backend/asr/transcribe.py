#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""mlx-whisper 转写脚本，供 Java 通过 ProcessBuilder 调用。
用法: python transcribe.py <audio> <out.json> [model] [language] [initial_prompt]
"""
import json
import sys
import time

import mlx_whisper


def main() -> int:
    if len(sys.argv) < 3:
        print("usage: transcribe.py <audio> <out.json> [model] [language] [initial_prompt]", file=sys.stderr)
        return 2

    audio, out = sys.argv[1], sys.argv[2]
    model = sys.argv[3] if len(sys.argv) > 3 and sys.argv[3] else "mlx-community/whisper-large-v3-turbo"
    raw_language = sys.argv[4].strip() if len(sys.argv) > 4 and sys.argv[4] else "zh"
    language = None if raw_language.lower() == "auto" else raw_language
    prompt = sys.argv[5] if len(sys.argv) > 5 and sys.argv[5] else None

    t0 = time.time()
    result = mlx_whisper.transcribe(
        audio,
        path_or_hf_repo=model,
        language=language,
        temperature=0.0,
        initial_prompt=prompt,
        condition_on_previous_text=False,
        verbose=False,
    )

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
