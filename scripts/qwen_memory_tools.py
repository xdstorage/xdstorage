#!/usr/bin/env python3
"""
THE TOOL-LOOP HARNESS (QWENTOOLS, docs/tasks/2.3.0/35): a llama.cpp-served QWEN
navigating the memory itself — FOUR flat functions (list/search/read/write), the
explicit schemas, the model decides which to call per question. The context carries
only what the model asked for (vs the v1's whole-memory dump — the token economy).

The setup:
  1. the sidecar with --write on the memory base (the seat holder; the MemoryEntry
     entity = the tools' TEST tree on the classpath):
        java -cp "tools/xdstorage-tools/target/xdstorage-tools-2.3.0.jar:\
tools/xdstorage-tools/target/test-classes:examples/task-manager/target/classes:\
$(cat examples/task-manager/target/cp.txt)" \
             io.github.xdstorage.tools.XdToolsCli sidecar /tmp/agent-memory --port 18096 --write
  2. the llama.cpp server WITH THE TOOL CALLS: llama-server … --jinja
  3. this script:
        QWEN_MODEL=<model> python3 scripts/qwen_memory_tools.py
     then the questions on stdin; quit/exit ends.

The env: QWEN_URL (default http://127.0.0.1:8080/v1/chat/completions),
QWEN_MODEL (default qwen), SIDECAR (default http://127.0.0.1:18096),
MAX_ROUNDS (default 6).
"""

import json
import os
import sys
import urllib.request

QWEN_URL = os.environ.get("QWEN_URL", "http://127.0.0.1:8080/v1/chat/completions")
QWEN_MODEL = os.environ.get("QWEN_MODEL", "qwen")
SIDECAR = os.environ.get("SIDECAR", "http://127.0.0.1:18096")
MAX_ROUNDS = int(os.environ.get("MAX_ROUNDS", "6"))

SYSTEM = (
    "You are the assistant for the XdStorage project (an embedded Java object storage"
    " with the human-readable YAML files). You have the MEMORY TOOLS over the project's"
    " knowledge base. When the question needs a fact about the project — search or list"
    " first, then read the specific note; cite the note's title in the answer. When the"
    " user says something worth remembering between the sessions — use memory_write."
    " Answer in the same language as the question."
)

# ── the tools the model sees (the flat schemas — the craft for the local models) ─────

TOOLS = [
    {"type": "function", "function": {
        "name": "memory_list",
        "description": "Lists every memory note: the one-line entries. Call this first when"
                       " exploring what the memory contains.",
        "parameters": {"type": "object", "properties": {}, "required": []}}},
    {"type": "function", "function": {
        "name": "memory_search",
        "description": "Searches the memory notes: the case-insensitive contains over the"
                       " title. Returns the matching notes with their ids.",
        "parameters": {"type": "object",
                       "properties": {"text": {"type": "string", "description": "the search text"}},
                       "required": ["text"]}}},
    {"type": "function", "function": {
        "name": "memory_read",
        "description": "Returns ONE memory record by its numeric id (the full record as JSON).",
        "parameters": {"type": "object",
                       "properties": {"id": {"type": "integer", "description": "the record id"}},
                       "required": ["id"]}}},
    {"type": "function", "function": {
        "name": "memory_write",
        "description": "Writes a NEW memory record (the knowledge worth keeping between the"
                       " sessions). The status = OPEN (the fresh) or DONE.",
        "parameters": {"type": "object",
                       "properties": {"title": {"type": "string"},
                                      "status": {"type": "string", "description": "OPEN or DONE"},
                                      "priority": {"type": "integer", "description": "1..5"}},
                       "required": ["title", "status"]}}},
]

# ── the sidecar client (the fresh export per call — 71 records read in milliseconds) ─

def http_json(url: str, data=None) -> object:
    payload = json.dumps(data).encode("utf-8") if data is not None else None
    request = urllib.request.Request(url, data=payload,
                                     headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.loads(response.read().decode("utf-8"))


def memory_records() -> list:
    dump = http_json(SIDECAR + "/export?class=Task")
    return dump.get("records", [])


# ── the tool implementations ──────────────────────────────────────────────────────────

def tool_memory_list(_: dict) -> str:
    records = memory_records()
    lines = [f"{len(records)} memory notes:"]
    for record in records:
        lines.append(f"- id={record.get('id')} [{record.get('status','')}] {record.get('title','')[:80]}")
    return "\n".join(lines)


def tool_memory_search(arguments: dict) -> str:
    text = str(arguments.get("text", "")).lower()
    hits = []
    for record in memory_records():
        title = str(record.get("title", ""))
        if text in title.lower():
            hits.append(f"id={record.get('id')} [{record.get('status','')}] {title[:90]}")
    return (f"{len(hits)} note(s) matching '{text}':\n" + "\n".join(hits)) if hits \
        else f"no notes matching '{text}'"


def tool_memory_read(arguments: dict) -> str:
    want = int(arguments.get("id", 0))
    for record in memory_records():
        if record.get("id") == want:
            return json.dumps(record, ensure_ascii=False)[:1500]
    return f"no record with id {want}"


def tool_memory_write(arguments: dict) -> str:
    fields = {"title": arguments.get("title", ""),
              "status": arguments.get("status", "OPEN")}
    if arguments.get("priority") is not None:
        fields["priority"] = arguments["priority"]
    result = http_json(SIDECAR + "/write",
                       {"op": "save", "class": "Task", "fields": fields})
    return "written: " + json.dumps(result, ensure_ascii=False)[:200]


def execute(name: str, arguments: dict) -> str:
    dispatch = {"memory_list": tool_memory_list, "memory_search": tool_memory_search,
                "memory_read": tool_memory_read, "memory_write": tool_memory_write}
    tool = dispatch.get(name)
    if tool is None:
        return f"unknown tool: {name}"
    try:
        return tool(arguments)
    except Exception as toolFailure:
        # the tool failure = the RESULT the model sees and adapts to — never a crash
        return f"the tool failed: {toolFailure}"


# ── the chat loop with the tool rounds ────────────────────────────────────────────────

def ask(messages: list) -> dict:
    payload = json.dumps({"model": QWEN_MODEL, "messages": [{"role": "system", "content": SYSTEM}]
                          + messages, "tools": TOOLS, "temperature": 0.3}).encode("utf-8")
    request = urllib.request.Request(QWEN_URL, data=payload,
                                     headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=600) as response:
        answer = json.loads(response.read().decode("utf-8"))
    message = answer["choices"][0]["message"]
    usage = answer.get("usage", {})
    print(f"   [tokens: prompt={usage.get('prompt_tokens')} completion={usage.get('completion_tokens')}]")
    return message


def main() -> None:
    print("the tool-loop harness ready. The questions:")
    messages = []
    for line in sys.stdin:
        question = line.strip()
        if not question:
            continue
        if question in ("quit", "exit"):
            break
        messages.append({"role": "user", "content": question})
        for _ in range(MAX_ROUNDS):
            message = ask(messages)
            calls = message.get("tool_calls") or []
            if calls:
                messages.append({"role": "assistant", "content": message.get("content") or "",
                                 "tool_calls": calls})
                for call in calls:
                    function = call.get("function", {})
                    arguments = function.get("arguments") or "{}"
                    try:
                        arguments = json.loads(arguments) if isinstance(arguments, str) else arguments
                    except json.JSONDecodeError:
                        arguments = {}
                    result = execute(function.get("name", ""), arguments if isinstance(arguments, dict) else {})
                    print(f"   [tool: {function.get('name')}({json.dumps(arguments, ensure_ascii=False)[:80]})]")
                    messages.append({"role": "tool", "tool_call_id": call.get("id"),
                                     "content": result[:1200]})
                continue
            print("---")
            print(message.get("content") or "(the empty answer)")
            print("---")
            break
        messages.clear()  # the stateless between the questions (the memory = the sidecar's)


if __name__ == "__main__":
    main()
