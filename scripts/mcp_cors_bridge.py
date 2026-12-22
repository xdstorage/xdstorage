#!/usr/bin/env python3
"""
THE CORS WRAPPER for the MCP bridge (the llama-ui case): the browser-side MCP
client (llama-ui on :8080) connects to this wrapper (:9901); every response
gets the CORS headers (the preflight OPTIONS included) and the traffic streams
transparently to the mcp-proxy upstream (:9900, the SSE ⇄ stdio bridge over
our knowledge-base MCP). SSE-safe: the pass-through flushes per chunk.

Run: python3 scripts/mcp_cors_bridge.py   → the client URL: http://127.0.0.1:9901/sse
"""

import http.server
import urllib.error
import urllib.request

import os
UPSTREAM = os.environ.get("MCP_UPSTREAM", "http://127.0.0.1:9900")
LISTEN_PORT = int(os.environ.get("MCP_CORS_PORT", "9901"))
CORS = {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Allow-Headers": "*",
    "Access-Control-Expose-Headers": "Mcp-Session-Id, Content-Type",
}
HOP = {"host", "connection", "content-length", "transfer-encoding",
       "origin", "access-control-request-method", "access-control-request-headers",
       "accept-encoding"}


class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        print("%s %s" % (self.command, self.path))

    def do_OPTIONS(self):
        self.send_response(204)
        for key, value in CORS.items():
            self.send_header(key, value)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_GET(self):
        self._proxy()

    def do_POST(self):
        self._proxy()

    def do_DELETE(self):
        self._proxy()

    def _proxy(self):
        length = int(self.headers.get("Content-Length", "0") or 0)
        body = self.rfile.read(length) if length else None
        request = urllib.request.Request(UPSTREAM + self.path, data=body,
                                         method=self.command)
        for key, value in self.headers.items():
            if key.lower() not in HOP:
                request.add_header(key, value)
        request.add_header("Accept-Encoding", "identity")
        try:
            upstream = urllib.request.urlopen(request, timeout=3600)
        except urllib.error.HTTPError as http_failure:
            upstream = http_failure
        except Exception as proxy_failure:
            self.send_response(502)
            for key, value in CORS.items():
                self.send_header(key, value)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        status = getattr(upstream, "status", None) or upstream.getcode()
        self.send_response(status)
        content_length = None
        for key, value in upstream.headers.items():
            if key.lower() in HOP or key.lower() in ("access-control-allow-origin",
                                                     "content-length"):
                continue
            self.send_header(key, value)
        for key, value in CORS.items():
            self.send_header(key, value)
        if content_length is None and upstream.headers.get("Content-Length"):
            # THE BOUNDED RESPONSE: the POST replies (the "Accepted" etc.) carry the
            # length — forward it and read EXACTLY that much, or the HTTP/1.1 client
            # reads the no-length body "until EOF" while the upstream keeps the
            # keep-alive → the fetch hangs forever (the llama-ui 10s abort)
            content_length = upstream.headers.get("Content-Length")
            self.send_header("Content-Length", content_length)
            self.end_headers()
            remaining = int(content_length)
            while remaining > 0:
                chunk = upstream.read(min(remaining, 4096))
                if not chunk:
                    break
                self.wfile.write(chunk)
                remaining -= len(chunk)
            return
        self.end_headers()
        try:
            # read(1), NOT read(n): the buffered reader BLOCKS until the full n —
            # the SSE events are tiny and the first byte would sit in the buffer
            # forever (the initialize-timeout bug, caught by the live handshake)
            while True:
                chunk = upstream.read(1)
                if not chunk:
                    break
                self.wfile.write(chunk)
                self.wfile.flush()
        except Exception as stream_failure:
            print("stream ended: %s" % stream_failure)


if __name__ == "__main__":
    print("the CORS wrapper on http://127.0.0.1:%d → upstream %s" % (LISTEN_PORT, UPSTREAM))
    http.server.ThreadingHTTPServer(("127.0.0.1", LISTEN_PORT), Handler).serve_forever()
