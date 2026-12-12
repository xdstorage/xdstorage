#!/usr/bin/env python3
"""
THE TOOL-LOOP HARNESS v3 (feature/memory-tags): a llama.cpp-served QWEN navigating
the memory by TAGS — the model sees the facet map first (memory_tags), narrows by
the tags + the text (memory_search), dives into a note (memory_read), writes its own
(memory_write). The context carries only what the model asked for.

The setup:
  1. the sidecar with --write on the memory base:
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
    " knowledge base. The workflow: call memory_tags FIRST to see the territory, then"
    " memory_search with the tags and/or the text to narrow, then memory_read for the"
    " full note. Cite the note slugs in the answers. When the user says something worth"
    " remembering between the sessions — use memory_write. Answer in the same language"
    " as the question."
)

TOOLS = [
    {"type": "function", "function": {
        "name": "memory_tags",
        "description": "THE ORIENTATION MAP: every tag in the memory with its count. Call"
                       " this FIRST to see the territory before digging.",
        "parameters": {"type": "object", "properties": {}, "required": []}}},
    {"type": "function", "function": {
        "name": "memory_search",
        "description": "Finds the memory notes by the tags and/or the text (the case-"
                       "insensitive contains over the title). Returns the matching notes"
                       " with their ids.",
        "parameters": {"type": "object",
                       "properties": {"tags": {"type": "string", "description": "the comma-"
                                           "separated tags — EVERY requested tag must be on"
                                           " the note (the ALL narrowing)"},
                                      "text": {"type": "string", "description": "the case-"
                                           "insensitive contains over the title"}},
                       "required": []}}},
    {"type": "function", "function": {
        "name": "memory_read",
        "description": "Returns ONE memory record by its numeric id (the full record as JSON).",
        "parameters": {"type": "object",
                       "properties": {"id": {"type": "integer", "description": "the record id"}},
                       "required": ["id"]}}},
    {"type": "function", "function": {
        "name": "memory_write",
        "description": "Writes a NEW memory record (the knowledge worth keeping between the"
                       " sessions). The tags = the comma-separated facets (e.g."
                       " 'engine,trap'). The status = OPEN (the fresh) or DONE.",
        "parameters": {"type": "object",
                       "properties": {"title": {"type": "string"},
                                      "tags": {"type": "string"},
                                      "status": {"type": "string", "description": "OPEN or DONE"},
                                      "priority": {"type": "integer", "description": "1..5"}},
                       "required": ["title"]}}},
]

def http_json(url: str, data=None) -> object:
    payload = json.dumps(data).encode("utf-8") if data is not None else None
    request = urllib.request.Request(url, data=payload,
                                     headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.loads(response.read().decode("utf-8"))


def memory_records() -> list:
    dump = http_json(SIDECAR + "/export?class=Task")
    return dump.get("records", [])


def tool_memory_tags(_: dict) -> str:
    tags = {}
    for record in memory_records():
        for tag in record.get("tags") or []:
            tags[tag] = tags.get(tag, 0) + 1
    lines = [f"{tag}: {count}" for tag, count in sorted(tags.items(), key=lambda kv: -kv[1])]
    return "the memory tags (the orientation map):\n" + "\n".join(lines) if lines else \
        "the memory is empty"


def tool_memory_search(arguments: dict) -> str:
    records = memory_records()
    tags_wanted = [t.strip().lower() for t in str(arguments.get("tags", "")).split(",") if t.strip()]
    text = str(arguments.get("text", "")).lower()
    hits = []
    for record in records:
        title = str(record.get("title", "")).lower()
        record_tags = [str(t).lower() for t in (record.get("tags") or [])]
        if tags_wanted and not all(any(w in rt for rt in record_tags) for w in tags_wanted):
            continue
        if text and text not in title:
            continue
        hits.append(f"id={record.get('id')} [{record.get('status','')}] {record.get('title','')[:90]}")
    header = f"{len(hits)} note(s)"
    if tags_wanted:
        header += f" tagged {','.join(tags_wanted)}"
    if text:
        header += f" containing '{text}'"
    return header + ":\n" + ("\n".join(hits) if hits else "(nothing)")


def tool_memory_read(arguments: dict) -> str:
    want = int(arguments.get("id", 0))
    for record in memory_records():
        if record.get("id") == want:
            return json.dumps(record, ensure_ascii=False)[:1500]
    return f"no record with id {want}"


def tool_memory_write(arguments: dict) -> str:
    fields = {"title": arguments.get("title", ""),
              "status": arguments.get("status", "OPEN")}
    if arguments.get("tags"):
        fields["tagNames"] = arguments["tags"]
    if arguments.get("priority") is not None:
        fields["priority"] = arguments["priority"]
    result = http_json(SIDECAR + "/write",
                       {"op": "save", "class": "Task", "fields": fields})
    return "written: " + json.dumps(result, ensure_ascii=False)[:200]


def execute(name: str, arguments: dict) -> str:
    dispatch = {"memory_tags": tool_memory_tags, "memory_search": tool_memory_search,
                "memory_read": tool_memory_read, "memory_write": tool_memory_write}
    tool = dispatch.get(name)
    if tool is None:
        return f"unknown tool: {name}"
    try:
        return tool(arguments)
    except Exception as toolFailure:
        return f"the tool failed: {toolFailure}"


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
    print("the tool-loop harness ready (memory_tags → search → read → write). The questions:")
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
                    print(f"   [tool: {function.get('name')}({json.dumps(arguments, ensure_ascii=False)[:100]})]")
                    messages.append({"role": "tool", "tool_call_id": call.get("id"),
                                     "content": result[:1500]})
                continue
            print("---")
            print(message.get("content") or "(the empty answer)")
            print("---")
            break
        messages.clear()  # the stateless between the questions (the memory = the sidecar's)


if __name__ == "__main__":
    main()
