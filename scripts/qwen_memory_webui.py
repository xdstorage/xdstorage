#!/usr/bin/env python3
"""
THE BROWSER CHAT over the memory tools (feature/memory-tags).

WHY IT EXISTS: llama-server's built-in web UI (:8080) talks to the model with NO
tool executor — the model's tool-call JSON dies in the UI, so the browser QWEN
sees the BASE model only (no memory: the invented slugs, the hallucinated
mechanisms — the control-run behavior). This script = the missing piece: a
minimal chat page whose server runs the SAME tool loop as
scripts/qwen_memory_tools.py (memory_tags → search → read → write over the
sidecar). Open the page, ask — QWEN digs the memory itself, the tool trace +
the tokens + the wall time print under each answer.

Run: python3 scripts/qwen_memory_webui.py   → http://127.0.0.1:18097

The env (the same as the harness): WEBUI_PORT (18097), QWEN_URL, QWEN_MODEL,
SIDECAR, MAX_ROUNDS.
"""

import json
import os
import sys
import time
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import qwen_memory_tools as h  # the SYSTEM, the TOOLS, the execute, the ask

WEBUI_PORT = int(os.environ.get("WEBUI_PORT", "18097"))
MAX_ROUNDS = int(os.environ.get("MAX_ROUNDS", "8"))
ACTIVITY = []  # the live tool-call feed the page polls while the answer cooks

PAGE = """<!doctype html>
<html lang="ru">
<head>
<meta charset="utf-8">
<title>QWEN + память XdStorage</title>
<style>
 body { font-family: sans-serif; max-width: 880px; margin: 24px auto; padding: 0 12px; background: #121212; color: #ddd; }
 h1 { font-size: 20px; margin-bottom: 2px; }
 .sub { color: #888; font-size: 13px; }
 #log { margin-top: 16px; }
 .q { background: #1d2d44; padding: 10px 12px; border-radius: 8px; margin: 14px 0 4px; white-space: pre-wrap; }
 .a { background: #1a1a1a; border-left: 3px solid #4a7; padding: 10px 12px; white-space: pre-wrap; }
 .trace { color: #7aa; font-size: 12px; margin: 6px 0 0 12px; white-space: pre-wrap; }
 .meta { color: #888; font-size: 12px; margin: 4px 0 0 12px; }
 .live { color: #9ab; font-size: 12px; margin: 4px 0 0 12px; white-space: pre-wrap; font-family: monospace; }
 .err { color: #f66; white-space: pre-wrap; margin: 6px 0 0 12px; }
 #bar { display: flex; gap: 8px; margin-top: 16px; }
 textarea { flex: 1; background: #1a1a1a; color: #ddd; border: 1px solid #444; border-radius: 6px; padding: 8px; min-height: 64px; font-family: inherit; }
 button { background: #2a6; color: #062; border: 0; border-radius: 6px; padding: 8px 18px; font-weight: bold; cursor: pointer; }
 button:disabled { opacity: .5; cursor: wait; }
</style>
</head>
<body>
<h1>QWEN + память XdStorage</h1>
<div class="sub">модель: <span id="model">…</span> · база: <span id="base">…</span> — вопросы идут через инструменты памяти (tags → search → read), как в терминальном харнессе</div>
<div id="log"></div>
<div id="bar">
 <textarea id="q" placeholder="Спроси что-нибудь о проекте…"></textarea>
 <button id="send">Спросить</button>
</div>
<script>
const log = document.getElementById('log');
const btn = document.getElementById('send');
const qbox = document.getElementById('q');
fetch('/health').then(r => r.json()).then(hh => {
  document.getElementById('model').textContent = hh.model;
  document.getElementById('base').textContent = hh.sidecar + (hh.notes ? ' · ' + hh.notes + ' заметок' : '');
});
function add(cls, text) {
  const d = document.createElement('div');
  d.className = cls;
  d.textContent = text;
  log.appendChild(d);
  return d;
}
let pollTimer = null, since = -1;
function startPoll() {
  since = -1;
  const live = add('live', '');
  pollTimer = setInterval(async () => {
    try {
      const r = await fetch('/activity?since=' + since);
      const d = await r.json();
      since = d.next;
      for (const e of d.events) {
        const line = document.createElement('div');
        line.textContent = e;
        live.appendChild(line);
      }
    } catch (e) {}
  }, 1500);
}
function stopPoll() { if (pollTimer) { clearInterval(pollTimer); pollTimer = null; } }
btn.onclick = async () => {
  const question = qbox.value.trim();
  if (!question) return;
  add('q', question);
  qbox.value = '';
  btn.disabled = true;
  startPoll();
  const wait = add('meta', 'QWEN копается в памяти…');
  try {
    const r = await fetch('/ask', {method: 'POST', headers: {'Content-Type': 'application/json'},
                                   body: JSON.stringify({question})});
    const data = await r.json();
    stopPoll();
    wait.remove();
    if (data.error) { add('err', 'Ошибка: ' + data.error); }
    else {
      for (const t of data.trace) {
        add('trace', '→ ' + t.tool + ' ' + JSON.stringify(t.args) + '  |  ' + t.preview.split('\\n')[0]);
      }
      add('a', data.answer);
      add('meta', data.wall + ' с · ' + data.tokens.prompt + ' prompt + ' + data.tokens.completion + ' completion токенов');
    }
  } catch (e) { stopPoll(); wait.remove(); add('err', 'Ошибка: ' + e); }
  btn.disabled = false;
};
</script>
</body>
</html>
"""


def final_ask(messages: list) -> dict:
    """The loop exhausted without a text answer — one last call with NO tools:
    the model must answer from what it gathered (the standard harness trick)."""
    payload = json.dumps({"model": h.QWEN_MODEL, "messages": [{"role": "system", "content": h.SYSTEM}]
                          + messages + [{"role": "user", "content":
                          "Answer the user's question now, using the notes you have"
                          " read. Cite the note slugs."}], "temperature": 0.3}).encode("utf-8")
    request = urllib.request.Request(h.QWEN_URL, data=payload,
                                     headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=1800) as response:
        answer = json.loads(response.read().decode("utf-8"))
    message = answer["choices"][0]["message"]
    usage = answer.get("usage", {})
    print("   [final no-tools call]")
    return message, usage


def run_question(question: str) -> dict:
    """The same loop as the terminal harness: the tool calls until the answer."""
    messages = [{"role": "user", "content": question}]
    trace = []
    prompt_total = 0
    completion_total = 0
    started = time.time()
    answer = ""
    for _ in range(MAX_ROUNDS):
        ACTIVITY.append(time.strftime("%H:%M:%S") + " · the model is thinking…")
        message, usage = h.ask(messages)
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
                tool_started = time.time()
                ACTIVITY.append("→ " + function.get("name", "?") + " "
                                + json.dumps(arguments, ensure_ascii=False)[:90])
                result = h.execute(function.get("name", ""),
                                   arguments if isinstance(arguments, dict) else {})
                ACTIVITY.append("  ← done in %.1fs, %d chars"
                                % (time.time() - tool_started, len(result)))
                trace.append({"tool": function.get("name", "?"), "args": arguments,
                              "preview": result[:140]})
                messages.append({"role": "tool", "tool_call_id": call.get("id"),
                                 "content": result[:h.READ_LIMIT]})
            continue
        answer = message.get("content") or "(the empty answer)"
        break
    if not answer.strip():
        message, usage = final_ask(messages)
        prompt_total += usage.get("prompt_tokens") or 0
        completion_total += usage.get("completion_tokens") or 0
        answer = message.get("content") or "(the empty answer)"
    return {"answer": answer, "trace": trace,
            "tokens": {"prompt": prompt_total, "completion": completion_total},
            "wall": round(time.time() - started, 1)}


def notes_count() -> int:
    try:
        return len(h.memory_records())
    except Exception:
        return 0


class Handler(BaseHTTPRequestHandler):

    def _send(self, code: int, body: str, ctype: str = "application/json; charset=utf-8") -> None:
        data = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self) -> None:
        if self.path == "/":
            self._send(200, PAGE, "text/html; charset=utf-8")
        elif self.path.startswith("/activity"):
            since = -1
            if "since=" in self.path:
                try:
                    since = int(self.path.split("since=")[1])
                except ValueError:
                    since = -1
            if since < 0:
                self._send(200, json.dumps({"next": len(ACTIVITY), "events": []}))
            else:
                self._send(200, json.dumps({"next": len(ACTIVITY),
                                            "events": ACTIVITY[since:]}))
        elif self.path == "/health":
            self._send(200, json.dumps({"ok": True, "model": h.QWEN_MODEL,
                                        "sidecar": h.SIDECAR, "notes": notes_count()}))
        else:
            self._send(404, json.dumps({"error": "not found"}))

    def do_POST(self) -> None:
        if self.path != "/ask":
            self._send(404, json.dumps({"error": "not found"}))
            return
        length = int(self.headers.get("Content-Length", "0") or 0)
        try:
            question = str(json.loads(self.rfile.read(length).decode("utf-8"))
                           .get("question", "")).strip()
        except Exception:
            question = ""
        if not question:
            self._send(400, json.dumps({"error": "the question is empty"}))
            return
        try:
            self._send(200, json.dumps(run_question(question), ensure_ascii=False))
        except Exception as failure:
            self._send(502, json.dumps({"error": str(failure)[:300]}, ensure_ascii=False))

    def log_message(self, fmt, *args) -> None:
        pass  # the quiet server


if __name__ == "__main__":
    print(f"the browser chat over the memory: http://127.0.0.1:{WEBUI_PORT} "
          f"(model {h.QWEN_MODEL}, sidecar {h.SIDECAR})")
    ThreadingHTTPServer(("127.0.0.1", WEBUI_PORT), Handler).serve_forever()
