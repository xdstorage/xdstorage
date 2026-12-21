#!/usr/bin/env python3
"""CIWIN (docs/tasks/2.3.0/81-ci-windows-tools.md): the MCP stdio handshake smoke
on the REAL Windows runner.

Why this exists: the 75-class defects (the platform-default-charset stdout) hide
from every UTF-8-default platform. The XdMcpStdoutEncodingPinTest forces
windows-1251 on every leg, but the REAL windows-latest runner adds the native
platform default, the native pipe behavior and the native process spawn — this
smoke proves the whole handshake end to end there.

The contract:
  1. spawn `XdToolsCli mcp <empty folder>` (read-only; the one-jar launch);
  2. send initialize + tools/list;
  3. decode the replies STRICTLY as UTF-8 — any platform-charset byte = the red;
  4. the replies parse as JSON-RPC; the tools carry the memory_* + storage_* families;
  5. the non-ASCII marker (the em dash in the initialize instructions) survives —
     a charset-mangled reply loses it.
"""
import json
import os
import subprocess
import sys
import tempfile

JAR = os.path.join("tools", "xdstorage-tools", "target", "xdstorage-tools-2.3.0.jar")
MAIN = "io.github.xdstorage.tools.XdToolsCli"

INITIALIZE = ('{"jsonrpc":"2.0","id":1,"method":"initialize","params":'
              '{"protocolVersion":"2025-03-26","capabilities":{},'
              '"clientInfo":{"name":"ciwin-smoke","version":"1"}}}')
TOOLS_LIST = '{"jsonrpc":"2.0","id":2,"method":"tools/list"}'


def main() -> int:
    if not os.path.exists(JAR):
        print("CIWIN: the tools jar is missing — build the tools module first")
        return 2
    with tempfile.TemporaryDirectory() as tmp:
        db = os.path.join(tmp, "db")
        proc = subprocess.Popen(
            ["java", "-cp", JAR, MAIN, "mcp", db],
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,
        )
        try:
            wire, _ = proc.communicate(
                (INITIALIZE + "\n" + TOOLS_LIST + "\n").encode("utf-8"),
                timeout=180,
            )
        finally:
            if proc.poll() is None:
                proc.kill()

    # 3) THE STRICT UTF-8 DECODE — the platform-charset bytes die here
    try:
        text = wire.decode("utf-8", errors="strict")
    except UnicodeDecodeError as failure:
        print("CIWIN RED: the replies are not UTF-8 —", failure)
        return 1

    # 4) the JSON-RPC shape
    replies = {}
    for line in text.splitlines():
        line = line.strip()
        if not line:
            continue
        message = json.loads(line)
        if isinstance(message.get("id"), int):
            replies[message["id"]] = message
    if 1 not in replies or 2 not in replies:
        print("CIWIN RED: the handshake replies missing:", sorted(replies))
        return 1

    server = replies[1]["result"]["serverInfo"]
    tools = [t["name"] for t in replies[2]["result"]["tools"]]
    for expected in ("storage_describe", "storage_fulltext_search",
                     "memory_read", "memory_search"):
        if expected not in tools:
            print("CIWIN RED: the tool missing from tools/list:", expected)
            return 1

    # 5) the non-ASCII marker survived the wire
    if "\u2014" not in text:
        print("CIWIN RED: the em dash lost on the wire — the charset mangled it")
        return 1

    print("CIWIN handshake: OK — server={}, tools={}, strict UTF-8 + em dash on the wire".format(
        server.get("name"), len(tools)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
