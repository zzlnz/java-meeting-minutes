#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""faster-whisper 转写脚本（CPU int8，跨平台），供 Java 通过 ProcessBuilder 调用。
用法: python transcribe_faster.py <audio> <out.json> [model] [language] [initial_prompt]
输出契约与 transcribe.py 一致：{text, language, duration, elapsed, segments}
"""
import json
import sys
import time

from faster_whisper import WhisperModel


def main() -> int:
    if len(sys.argv) < 3:
        print("usage: transcribe_faster.py <audio> <out.json> [model] [language] [initial_prompt]",
              file=sys.stderr)
        return 2

    audio, out = sys.argv[1], sys.argv[2]
    model = sys.argv[3] if len(sys.argv) > 3 and sys.argv[3] else "deepdml/faster-whisper-large-v3-turbo-ct2"
    raw_language = sys.argv[4].strip() if len(sys.argv) > 4 and sys.argv[4] else "zh"
    language = None if raw_language.lower() == "auto" else raw_language
    prompt = sys.argv[5] if len(sys.argv) > 5 and sys.argv[5] else None

    t0 = time.time()
    engine = WhisperModel(model, device="cpu", compute_type="int8")
    segments, info = engine.transcribe(
        audio,
        language=language,
        temperature=0.0,
        initial_prompt=prompt,
        condition_on_previous_text=False,
        vad_filter=True,
    )

    segs = [{"start": s.start, "end": s.end, "text": (s.text or "").strip()} for s in segments]
    data = {
        "text": "".join(s["text"] for s in segs).strip(),
        "language": info.language,
        "duration": info.duration,
        "elapsed": round(time.time() - t0, 2),
        "segments": segs,
    }
    with open(out, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)
    return 0


if __name__ == "__main__":
    sys.exit(main())