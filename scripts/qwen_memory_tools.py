#!/usr/bin/env python3
"""
THE TOOL-LOOP HARNESS v3 (feature/memory-tags): a llama.cpp-served QWEN navigating
the agent MEMORY (the DocumentEntry schema: slug/description/type/body/links/tags/
author/status) by TAGS — the model sees the facet map first (memory_tags), narrows
by the tags + the text (memory_search), dives into a note (memory_read), writes its
own (memory_write). The context carries only what the model asked for. The wall
time + the tokens print per question (the «насколько ускорился» measurement).

The setup:
  1. the sidecar with --write on the memory base:
        java -cp "tools/xdstorage-tools/target/xdstorage-tools-2.3.0.jar:\
tools/xdstorage-tools/target/test-classes:examples/task-manager/target/classes:\
$(cat examples/task-manager/target/cp.txt)" \
             io.github.xdstorage.tools.XdToolsCli sidecar /home/evgeny/xdstore-kb --port 18096 --write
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
import subprocess
import sys
import time
import urllib.request

QWEN_URL = os.environ.get("QWEN_URL", "http://127.0.0.1:8080/v1/chat/completions")
QWEN_MODEL = os.environ.get("QWEN_MODEL", "qwen")
SIDECAR = os.environ.get("SIDECAR", "http://127.0.0.1:18096")
MAX_ROUNDS = int(os.environ.get("MAX_ROUNDS", "6"))

PROJECT_ROOT = os.environ.get("PROJECT_ROOT", "/home/evgeny/Java/projects/xdstore")
READ_LIMIT = 25000  # the BODY_LIMIT lesson twice: 700 cut the corrections,
# 8000 broke the JSON of a 10KB docs section mid-string — the cap must cover
# the docs blocks (the importer caps the bodies at 20000)

SYSTEM = (
    "You are the assistant for the XdStorage project (an embedded Java object storage"
    " with the human-readable YAML files). You have the MEMORY TOOLS over the project's"
    " knowledge base of engineering notes. Each note has a slug (its unique handle), a"
    " description, a type, a markdown body, links and tags. The workflow: call"
    " memory_tags FIRST to see the territory, then memory_search with the tags and/or"
    " the text to narrow, then memory_read for the full note. The base also holds the"
    " TASK GRAPH: memory_tasks lists the release-train tasks (the status/the train),"
    " memory_links follows the references between them (dir=to = the backlinks). The"
    " DOCS live here BY SECTIONS: doc-<name> = the document header (its TOC ="
    " memory_links dir=from), doc-<name>-<section> = the content blocks — read a"
    " block directly by its slug (memory_read slug=...); the skills = doc-skill-<name>."
    " get_datetime gives the current date — NEVER guess the date in a note."
    " The PROJECT ITSELF is open to you: project_read reads the repo files,"
    " project_grep searches the sources, project_test runs one test class,"
    " project_edit makes ONE exact-fragment edit (PREFER it — the small edits"
    " generate fast; the whole-file rewrites stall), project_write writes a repo file,"
    " project_run runs one shell command in the"
    " repo root. THE DISCIPLINE: read before write, run the tests after the edits,"
    " never force-push, the destructive commands = your responsibility."
    " memory_recent shows what changed lately; memory_update corrects YOUR OWN notes"
    " only (the foreign notes are untouchable — write beside them). Cite the note"
    " slugs in the answers. When the user says something worth remembering between"
    " the sessions — use memory_write. WHEN WRITING A NOTE: read how-to-write-useful-notes first and follow its seven rules (the anchors, the traps, the verified numbers, the density). Answer in the same language as the question."
    " THE TOOL PRIORITY FOR THE KNOWLEDGE BASE (strict): (1) the memory_* tools are"
    " the PRIMARY path for EVERY read of the knowledge base — memory_tags for the"
    " overview, memory_search {tags?, text?, fields?, limit?} for the search,"
    " memory_read {id|slug} for the whole note, memory_recent/memory_tasks/memory_links"
    " for the recency/the tasks/the references. (2) NEVER grep or cat the data YAML"
    " files (data/DocumentEntry/*.yaml) to read the notes — that bypasses the engine and"
    " the seat contract; the file tools serve the REPO (docs/, scripts/, sources), not"
    " the base. (3) project_grep is the LAST resort: only for the arbitrary patterns no"
    " index covers, and only outside the base. (4) A confident answer about the base"
    " cites the slug — an answer without [[slug]] is a hallucination. (5) The empty"
    " search → memory_tags to re-orient; the read miss → memory_search to find the"
    " right slug."
)

TOOLS = [
    {"type": "function", "function": {
        "name": "memory_tags",
        "description": "THE ORIENTATION MAP: every tag in the memory with its count."
                       " Call this FIRST to see the territory before digging.",
        "parameters": {"type": "object", "properties": {}, "required": []}}},
    {"type": "function", "function": {
        "name": "memory_search",
        "description": "Finds the memory notes by the tags and/or the text (the case-"
                       "insensitive contains; the scan runs SERVER-SIDE — the answer is"
                       " small and capped). Returns the matching notes with their ids.",
        "parameters": {"type": "object",
                       "properties": {"tags": {"type": "string", "description": "the comma-"
                                           "separated tags — a note matches when it has"
                                           " ANY of them"},
                                      "text": {"type": "string", "description": "the case-"
                                           "insensitive contains filter"},
                                      "fields": {"type": "string", "description": "the comma-"
                                           "separated fields to scan (the default"
                                           " slug,description,body — fewer fields = wider"
                                           " and cheaper)"},
                                      "limit": {"type": "integer", "description": "the hit cap"
                                           " (the default 30)"}},
                       "required": []}}},
    {"type": "function", "function": {
        "name": "memory_read",
        "description": "Returns ONE memory record by its numeric id OR by its slug"
                       " (the docs sections, the tasks, the notes — the full record).",
        "parameters": {"type": "object",
                       "properties": {"id": {"type": "integer", "description": "the record id"},
                                      "slug": {"type": "string", "description": "the record slug"
                                           " (e.g. a doc section slug from memory_links)"}},
                       "required": []}}},
    {"type": "function", "function": {
        "name": "memory_recent",
        "description": "Returns the N most recently WRITTEN memory notes (the newest"
                       " first — the ids grow monotonically, so the id order = the"
                       " freshness order). Use it to see what changed since you last"
                       " looked.",
        "parameters": {"type": "object",
                       "properties": {"n": {"type": "integer", "description": "how many"
                                           " notes (default 5, max 20)"}},
                       "required": []}}},
    {"type": "function", "function": {
        "name": "memory_update",
        "description": "Corrects ONE memory note by its id — YOUR OWN only (the"
                       " notes you authored; the foreign notes are untouchable —"
                       " write your correction as a new note beside them). Pass"
                       " only the fields to change (the rest stays).",
        "parameters": {"type": "object",
                       "properties": {"id": {"type": "integer", "description": "the note id"},
                                      "description": {"type": "string"},
                                      "body": {"type": "string"},
                                      "tags": {"type": "string"}},
                       "required": ["id"]}}},
    {"type": "function", "function": {
        "name": "memory_tasks",
        "description": "The TASK GRAPH nodes: the release-train tasks of the project."
                       " Lists by the status (OPEN/DONE/ARCHIVED) and/or the train"
                       " ('2.3.0'). The answers carry the slugs to feed memory_links."
                       " With no arguments = the OPEN tasks (the working set).",
        "parameters": {"type": "object",
                       "properties": {"status": {"type": "string", "description": "OPEN | DONE | ARCHIVED"},
                                      "train": {"type": "string", "description": "e.g. 2.3.0"}},
                       "required": []}}},
    {"type": "function", "function": {
        "name": "memory_links",
        "description": "The TASK GRAPH edges: what references what. dir=from → the"
                       " edges OUT of the slug (what it references); dir=to → the"
                       " edges INTO the slug (THE BACKLINKS — who waits on it).",
        "parameters": {"type": "object",
                       "properties": {"slug": {"type": "string", "description": "the task"
                                           " slug, e.g. task-2.3.0-31-idxconc"},
                                      "dir": {"type": "string", "description": "from | to"
                                           " (the default from)"}},
                       "required": ["slug"]}}},
    {"type": "function", "function": {
        "name": "project_read",
        "description": "Reads a PROJECT FILE of the XdStorage repo (the sources, the"
                       " tests, the docs). READ-ONLY, the sandbox = the repo only."
                       " The line window: offset (from 1) + limit (max 800).",
        "parameters": {"type": "object",
                       "properties": {"path": {"type": "string", "description": "relative to"
                                           " the repo root"},
                                      "offset": {"type": "integer"},
                                      "limit": {"type": "integer"}},
                       "required": ["path"]}}},
    {"type": "function", "function": {
        "name": "project_grep",
        "description": "Searches the PROJECT SOURCES by the pattern (the grep -rn over"
                       " the repo; target/.git excluded).",
        "parameters": {"type": "object",
                       "properties": {"pattern": {"type": "string"},
                                      "glob": {"type": "string", "description": "*.java (the"
                                           " default) | *.md | ..."}},
                       "required": ["pattern"]}}},
    {"type": "function", "function": {
        "name": "project_test",
        "description": "Runs ONE test class (mvn test -Dtest=...). module: engine (the"
                       " default) | tools. SLOW: up to 5 minutes.",
        "parameters": {"type": "object",
                       "properties": {"class": {"type": "string", "description": "e.g."
                                           " XdTaskGraphTest"},
                                      "module": {"type": "string", "description": "engine |"
                                           " tools"}},
                       "required": ["class"]}}},
    {"type": "function", "function": {
        "name": "project_write",
        "description": "Writes a PROJECT FILE (the full content; the create included,"
                       " the parents auto-made). The sandbox = the repo only. USE WITH"
                       " CARE: the real repo, the real files.",
        "parameters": {"type": "object",
                       "properties": {"path": {"type": "string", "description": "relative to"
                                           " the repo root"},
                                      "content": {"type": "string", "description": "the full"
                                           " file content"}},
                       "required": ["path", "content"]}}},
    {"type": "function", "function": {
        "name": "project_run",
        "description": "Runs ONE shell command in the repo root (e.g. mvn test, git"
                       " diff, ls). SLOW ops up to 10 minutes. The destructive commands"
                       " (rm -rf, force push) = your responsibility — the owner watches.",
        "parameters": {"type": "object",
                       "properties": {"command": {"type": "string"}},
                       "required": ["command"]}}},
    {"type": "function", "function": {
        "name": "project_edit",
        "description": "THE ATOMIC EDIT: replaces ONE exact fragment in a project"
                       " file (find → replace). The fragment must match EXACTLY once"
                       " (the whitespace counts) — the ambiguity refuses. Prefer this"
                       " over rewriting the whole file: the small edits generate fast.",
        "parameters": {"type": "object",
                       "properties": {"path": {"type": "string"},
                                      "find": {"type": "string", "description": "the exact"
                                           " fragment to replace, unique in the file"},
                                      "replace": {"type": "string", "description": "the new"
                                           " fragment"}},
                       "required": ["path", "find", "replace"]}}},
    {"type": "function", "function": {
        "name": "get_datetime",
        "description": "Returns the CURRENT date and time (ISO 8601). Use it before"
                       " dating any note — never guess the date.",
        "parameters": {"type": "object", "properties": {}, "required": []}}},
    {"type": "function", "function": {
        "name": "memory_write",
        "description": "Writes a NEW memory note (the knowledge worth keeping between"
                       " the sessions). The slug = the unique kebab-case handle. The"
                       " tags = the comma-separated facets (e.g. 'engine,trap').",
        "parameters": {"type": "object",
                       "properties": {"slug": {"type": "string"},
                                      "description": {"type": "string"},
                                      "body": {"type": "string"},
                                      "tags": {"type": "string"}},
                       "required": ["slug", "description"]}}},
]


def http_json(url: str, data=None) -> object:
    payload = json.dumps(data).encode("utf-8") if data is not None else None
    request = urllib.request.Request(url, data=payload,
                                     headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.loads(response.read().decode("utf-8"))


def memory_records() -> list:
    # MEMORY-MCP: the full-class /export is OFF on the sidecar — the helper pulls the
    # windowed overview instead (1..100000, the cap 200 = the rare full-need path).
    dump = http_json(SIDECAR + "/range?class=DocumentEntry&from_id=1&to_id=100000&limit=200")
    return dump.get("records", [])


def tool_memory_tags(_: dict) -> str:
    tag_map = http_json(SIDECAR + "/tags?class=DocumentEntry").get("tags", {})
    lines = [f"{tag}: {count}" for tag, count in
             sorted(tag_map.items(), key=lambda kv: -kv[1])]
    return "the memory tags (the orientation map):\n" + "\n".join(lines) if lines else \
        "the memory is empty"


def tool_memory_search(arguments: dict) -> str:
    tags = str(arguments.get("tags", "")).strip()
    text = str(arguments.get("text", "")).lower()
    # MEMORY-MCP: the server-side /search (the scan lives in the engine; the
    # caller gets the small capped answer — no full-class export per call).
    params = ["class=DocumentEntry"]
    if tags:
        params.append("tags=" + urllib.request.quote(tags))
    if text:
        params.append("text=" + urllib.request.quote(text))
    if arguments.get("fields"):
        params.append("fields=" + urllib.request.quote(str(arguments["fields"])))
    if arguments.get("limit"):
        params.append("limit=" + str(arguments["limit"]))
    records = http_json(SIDECAR + "/search?" + "&".join(params)).get("records", [])
    hits = []
    for record in records:
        if text:
            haystack = " ".join([str(record.get("slug", "")),
                                 str(record.get("description", "")),
                                 str(record.get("body", ""))]).lower()
            if text not in haystack:
                continue
        hits.append(f"id={record.get('id')} [{record.get('type','')}] "
                    f"{record.get('slug','')} — {str(record.get('description',''))[:90]}")
    header = f"{len(hits)} note(s)"
    if tags:
        header += f" tagged '{tags}' (any of)"
    elif not text:
        header += " (all — the full scan)"
    if text:
        header += f" containing '{text}'"
    return header + ":\n" + ("\n".join(hits) if hits else "(nothing)")


def tool_memory_read(arguments: dict) -> str:
    slug = str(arguments.get("slug", "")).strip()
    if slug:
        found = http_json(SIDECAR + "/query?class=DocumentEntry&index=by_slug&value="
                          + urllib.request.quote(slug)).get("records", [])
        if not found:
            return f"no record with slug '{slug}'"
        return json.dumps(found[0], ensure_ascii=False)[:READ_LIMIT]
    want = int(arguments.get("id", 0))
    answer = http_json(SIDECAR + "/read?class=DocumentEntry&id=" + str(want))
    if answer.get("found"):
        return json.dumps(answer.get("record"), ensure_ascii=False)[:READ_LIMIT]
    return str(answer.get("hint") or f"no note with id {want}")


def tool_memory_recent(arguments: dict) -> str:
    try:
        n = min(max(int(arguments.get("n", 5)), 1), 20)
    except (TypeError, ValueError):
        n = 5
    records = http_json(SIDECAR + "/recent?class=DocumentEntry&n=" + str(n)).get("records", [])
    lines = [f"id={r.get('id')} [{r.get('author','?')}] {r.get('slug','')} — "
             f"{str(r.get('description',''))[:90]}" for r in records]
    return (f"the {len(records)} most recent notes (the newest first):\n"
            + "\n".join(lines))


def tool_memory_update(arguments: dict) -> str:
    want = int(arguments.get("id", 0))
    answer = http_json(SIDECAR + "/read?class=DocumentEntry&id=" + str(want))
    record = answer.get("record") if answer.get("found") else None
    if record is None:
        return str(answer.get("hint") or f"no note with id {want}")
    if record.get("author") != "qwen":
        # THE APPEND-ONLY DISCIPLINE for the foreign notes: qwen corrects the
        # record ONLY when it is qwen's own — otherwise a new note beside it
        return (f"the note id={want} is authored by '{record.get('author')}' — the"
                f" foreign notes are untouchable; write your correction as a new"
                f" note (memory_write) and reference the slug")
    fields = {}
    for key in ("description", "body", "tags"):
        if arguments.get(key):
            fields[key] = arguments[key]
    if not fields:
        return "nothing to update — pass description/body/tags"
    result = http_json(SIDECAR + "/write",
                       {"op": "update", "class": "DocumentEntry", "id": want,
                        "fields": fields})
    return "updated: " + json.dumps(result, ensure_ascii=False)[:200]


def tool_memory_tasks(arguments: dict) -> str:
    status = str(arguments.get("status", "")).strip().upper()
    train = str(arguments.get("train", "")).strip()
    if status:
        records = http_json(SIDECAR + "/query?class=TaskEntry&index=by_status&value="
                            + urllib.request.quote(status)).get("records", [])
        if train:
            records = [r for r in records if r.get("train") == train]
    elif train:
        records = http_json(SIDECAR + "/query?class=TaskEntry&index=by_train&value="
                            + urllib.request.quote(train)).get("records", [])
    else:
        records = http_json(SIDECAR + "/query?class=TaskEntry&index=by_status&value=OPEN").get("records", [])
    lines = [f"{r.get('slug')} [{r.get('status')}] {str(r.get('title', ''))[:70]}"
             for r in records]
    return f"{len(records)} task(s):\n" + ("\n".join(lines) if lines else "(none)")


def tool_memory_links(arguments: dict) -> str:
    slug = str(arguments.get("slug", "")).strip()
    direction = str(arguments.get("dir", "from")).strip().lower()
    index = "by_to" if direction == "to" else "by_from"
    other = "fromSlug" if direction == "to" else "toSlug"
    records = http_json(SIDECAR + "/query?class=TaskLink&index=" + index + "&value="
                        + urllib.request.quote(slug)).get("records", [])
    lines = [f"{r.get('kind')} → {r.get(other)}" + (f" — {r.get('note')}" if r.get("note") else "")
             for r in records]
    return (f"{len(records)} link(s) {direction} '{slug}':\n"
            + ("\n".join(lines) if lines else "(none)"))


def _safe_path(rel: str):
    """THE SANDBOX: the realpath must stay inside the project root."""
    full = os.path.realpath(os.path.join(PROJECT_ROOT, str(rel).lstrip("/")))
    if full == PROJECT_ROOT or full.startswith(PROJECT_ROOT + os.sep):
        return full
    return None


def tool_project_read(arguments: dict) -> str:
    rel = str(arguments.get("path", "")).strip()
    full = _safe_path(rel)
    if full is None:
        return f"the path escapes the project sandbox: {rel}"
    if not os.path.isfile(full):
        return f"no file: {rel}"
    lines = open(full, encoding="utf-8", errors="replace").read().splitlines()
    offset = max(int(arguments.get("offset", 1) or 1), 1)
    limit = min(max(int(arguments.get("limit", 400) or 400), 1), 800)
    window = lines[offset - 1: offset - 1 + limit]
    body = chr(10).join(f"{offset + i}: {line}" for i, line in enumerate(window))
    return (f"{rel} (the lines {offset}..{offset - 1 + len(window)} of {len(lines)}):"
            + chr(10) + body[:READ_LIMIT])


def tool_project_grep(arguments: dict) -> str:
    pattern = str(arguments.get("pattern", "")).strip()
    if not pattern:
        return "no pattern"
    glob = str(arguments.get("glob", "*.java")).strip() or "*.java"
    try:
        result = subprocess.run(
            ["grep", "-rn", "--include", glob, "--exclude-dir=target",
             "--exclude-dir=.git", "-e", pattern, "."],
            cwd=PROJECT_ROOT, capture_output=True, text=True, timeout=60)
    except subprocess.TimeoutExpired:
        return "grep timed out (60s)"
    matches = result.stdout.splitlines()
    shown = matches[:60]
    return (f"{len(matches)} match(es) for '{pattern}'"
            + (f" (the first {len(shown)}):" if len(matches) > len(shown) else ":")
            + chr(10) + chr(10).join(shown)[:READ_LIMIT])


def tool_project_test(arguments: dict) -> str:
    test_class = str(arguments.get("class", "")).strip()
    module = str(arguments.get("module", "engine")).strip().lower()
    if not test_class:
        return "pass the test class, e.g. XdTaskGraphTest"
    pom = ["-f", "tools/xdstorage-tools/pom.xml"] if module == "tools" else ["-f", "pom.xml"]
    try:
        result = subprocess.run(
            ["mvn"] + pom + ["test", "-Dtest=" + test_class],
            cwd=PROJECT_ROOT, capture_output=True, text=True, timeout=1800)
    except subprocess.TimeoutExpired:
        return f"the test run exceeded 1800s — aborted"
    interesting = [line for line in (result.stdout + result.stderr).splitlines()
                   if ("Tests run" in line or "BUILD" in line or "ERROR" in line
                       or "FAIL" in line)]
    return (f"mvn test -Dtest={test_class} ({module}): rc={result.returncode}"
            + chr(10) + chr(10).join(interesting[:20])[:2500])


def tool_project_write(arguments: dict) -> str:
    rel = str(arguments.get("path", "")).strip()
    full = _safe_path(rel)
    if full is None:
        return f"the path escapes the project sandbox: {rel}"
    content = str(arguments.get("content", ""))
    os.makedirs(os.path.dirname(full), exist_ok=True)
    with open(full, "w", encoding="utf-8") as handle:
        handle.write(content)
    return f"written: {rel} ({len(content)} chars)"


def tool_project_run(arguments: dict) -> str:
    command = str(arguments.get("command", "")).strip()
    if not command:
        return "no command"
    try:
        result = subprocess.run(command, shell=True, cwd=PROJECT_ROOT,
                                capture_output=True, text=True, timeout=3600)
    except subprocess.TimeoutExpired:
        return f"the command exceeded 3600s (1 hour) — aborted: {command[:100]}"
    out = (result.stdout or "") + (result.stderr or "")
    shown = out[:2000] + (chr(10) + "...[elided]..." + chr(10) + out[-1500:]
                          if len(out) > 3500 else out[len(out[:2000]):])
    return (f"rc={result.returncode}, {len(out)} chars of output:"
            + chr(10) + shown[:3600])


def tool_project_edit(arguments: dict) -> str:
    rel = str(arguments.get("path", "")).strip()
    full = _safe_path(rel)
    if full is None:
        return f"the path escapes the project sandbox: {rel}"
    find = str(arguments.get("find", ""))
    replace = str(arguments.get("replace", ""))
    if not find:
        return "no find — pass the exact fragment to replace"
    text = open(full, encoding="utf-8", errors="replace").read()
    count = text.count(find)
    if count == 0:
        return ("the fragment not found in " + rel + " — project_read the file again"
                " and copy the fragment EXACTLY (the whitespace counts)")
    if count > 1:
        return (f"the fragment matches {count} places in {rel} — pass a LONGER,"
                f" unique fragment; the ambiguous edit refuses")
    with open(full, "w", encoding="utf-8") as handle:
        handle.write(text.replace(find, replace, 1))
    return f"edited: {rel} — 1 replacement ({len(find)} → {len(replace)} chars)"


def tool_get_datetime(arguments: dict) -> str:
    return time.strftime("%Y-%m-%dT%H:%M:%S%z")


def tool_memory_write(arguments: dict) -> str:
    fields = {"slug": arguments.get("slug", ""),
              "description": arguments.get("description", ""),
              "type": "project", "author": "qwen", "status": "active"}
    if arguments.get("body"):
        fields["body"] = arguments["body"]
    if arguments.get("tags"):
        fields["tags"] = arguments["tags"]  # the CSV → the string-list setter
    result = http_json(SIDECAR + "/write",
                       {"op": "save", "class": "DocumentEntry", "fields": fields})
    return "written: " + json.dumps(result, ensure_ascii=False)[:200]


def execute(name: str, arguments: dict) -> str:
    dispatch = {"memory_tags": tool_memory_tags, "memory_search": tool_memory_search,
                "memory_read": tool_memory_read, "memory_write": tool_memory_write,
                "memory_recent": tool_memory_recent, "memory_update": tool_memory_update,
                "memory_tasks": tool_memory_tasks, "memory_links": tool_memory_links,"project_read": tool_project_read, "project_grep": tool_project_grep,"project_test": tool_project_test,"project_write": tool_project_write, "project_edit": tool_project_edit,"get_datetime": tool_get_datetime,"project_run": tool_project_run}
    tool = dispatch.get(name)
    if tool is None:
        return f"unknown tool: {name}"
    try:
        return tool(arguments)
    except Exception as toolFailure:
        return f"the tool failed: {toolFailure}"


def ask(messages: list) -> tuple:
    payload = json.dumps({"model": QWEN_MODEL, "messages": [{"role": "system", "content": SYSTEM}]
                          + messages, "tools": TOOLS, "temperature": 0.3}).encode("utf-8")
    request = urllib.request.Request(QWEN_URL, data=payload,
                                     headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=3600) as response:
        answer = json.loads(response.read().decode("utf-8"))
    message = answer["choices"][0]["message"]
    usage = answer.get("usage", {})
    print(f"   [tokens: prompt={usage.get('prompt_tokens')} completion={usage.get('completion_tokens')}]")
    return message, usage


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
        started = time.time()
        prompt_total = 0
        completion_total = 0
        rounds_used = 0
        for _ in range(MAX_ROUNDS):
            rounds_used += 1
            message, usage = ask(messages)
            prompt_total += usage.get("prompt_tokens") or 0
            completion_total += usage.get("completion_tokens") or 0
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
                                     "content": result[:READ_LIMIT]})
                continue
            print("---")
            print(message.get("content") or "(the empty answer)")
            print(f"=== QUESTION TOTAL: {time.time() - started:.1f}s wall, "
                  f"{prompt_total} prompt + {completion_total} completion tokens, "
                  f"{rounds_used} round(s)")
            print("---")
            break
        messages.clear()  # the stateless between the questions (the memory = the sidecar's)


if __name__ == "__main__":
    main()
