#!/usr/bin/env python3
"""
THE AGENT-MEMORY CHAT (feature/agent-memory, docs/tasks/2.3.0/30): a llama.cpp-served
QWEN reading the project memory from the XdStorage sidecar.

The setup:
  1. the sidecar serves the memory base (the mount, read-only):
        ./scripts/xdsidecar.sh examples/task-manager /home/evgeny/xdstore-kb --port 18096
     — the classpath must carry the DocumentEntry entity (the tools' TEST tree):
        java -cp "the-tools-jar:the-tools-target/test-classes:<the app classes>:<deps>" …
     (the experiment's own launch command is in the demo transcript)
  2. the llama.cpp server with the QWEN model on the GPU:
        llama-server -m qwen2.5-7b-instruct.gguf --port 8080
  3. this script:
        QWEN_MODEL=qwen2.5-7b-instruct python3 scripts/qwen_memory_chat.py

The v1 = DUMP-AND-ASK: the whole memory (the truncated view) goes into the system
prompt once; the questions run against it. The v2 (when the base grows) = the
indexed search per the question.

The env: QWEN_URL (default http://127.0.0.1:8080/v1/chat/completions),
QWEN_MODEL (default qwen), SIDECAR (default http://127.0.0.1:18096).
"""

import json
import re
import sys
import urllib.request

QWEN_URL = __import__("os").environ.get("QWEN_URL", "http://127.0.0.1:8080/v1/chat/completions")
QWEN_MODEL = __import__("os").environ.get("QWEN_MODEL", "qwen")
SIDECAR = __import__("os").environ.get("SIDECAR", "http://127.0.0.1:18096")
BODY_LIMIT = 2000  # the chars per note — the CORRECTIONS live at the tails of the long notes: the truncation cut the fresh fix from the model (the eval found it)


def http_get(url: str) -> str:
    with urllib.request.urlopen(url, timeout=30) as response:
        return response.read().decode("utf-8")


def load_memory() -> str:
    raw = http_get(f"{SIDECAR}/export?class=DocumentEntry")
    dump = json.loads(raw)
    parts = []
    for record in dump.get("records", []):
        slug = record.get("slug") or "?"
        kind = record.get("type") or "?"
        description = (record.get("description") or "").strip()
        body = (record.get("body") or "").strip()
        if len(body) > BODY_LIMIT:
            body = body[:BODY_LIMIT] + " …"
        parts.append(f"### {slug} ({kind})\n{description}\n{body}\n")
    return f"\n".join(parts)


def ask(memory: str, messages: list) -> str:
    system = (
        "You are the assistant for the XdStorage project — an embedded Java object "
        "storage that keeps data as human-readable YAML files (no server, no SQL).\n"
        "Below is THE PROJECT MEMORY: the distilled working notes from the senior "
        "engineer's sessions (the traps, the decisions, the recipes, the states). "
        "Answer the questions USING this memory; cite the note slugs you used.\n"
        "If the memory does not cover the question — say so plainly.\n\n"
        "=== THE PROJECT MEMORY ===\n" + memory + "\n=== END OF THE MEMORY ==="
    )
    print("   … the QWEN is thinking (the ~35k-token prefill + the reasoning;"
          " the first answer can take 5–30 minutes — the next ones come faster) …")
    payload = json.dumps({
        "model": QWEN_MODEL,
        "messages": [{"role": "system", "content": system}] + messages,
        "temperature": 0.3,
    }).encode("utf-8")
    request = urllib.request.Request(QWEN_URL, data=payload,
                                     headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=1800) as response:
        answer = json.loads(response.read().decode("utf-8"))
    content = answer["choices"][0]["message"]["content"] or ""
    # the reasoning models inline the <think> block into the content — strip it
    return re.sub(r"<think>.*?</think>", "", content, flags=__import__("re").S).strip()


def main() -> None:
    print("loading the memory from the sidecar…")
    memory = load_memory()
    print(f"the memory loaded: {len(memory)} chars. The questions:")
    messages = []
    for line in sys.stdin:
        question = line.strip()
        if not question:
            continue
        if question in ("quit", "exit"):
            break
        messages.append({"role": "user", "content": question})
        answer = ask(memory, messages)
        messages.clear()  # the standalone Q&A: the memory lives in the system prompt;
                          # the growing history would re-prefill and slow every next question
        print("---")
        print(answer)
        print("---")


if __name__ == "__main__":
    main()
