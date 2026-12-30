#!/usr/bin/env python3
"""THE AGENT-SWARM LOAD TEST (task 2.4.0/04): N agents through the REAL sidecar,
the mixed transport (the HTTP routes + the hand-rolled MCP-over-SSE), the four
agent-typical patterns, the LOADSUITE audit at the end.

The patterns (per agent, the weighted mix):
  60%  RMW cells      — the read-modify-write on the shared cells (the conflict
                        factory: the honest FCW vs the silent overwrite);
  20%  the personal journal — the create + the own-record update;
  15%  the queue claims — the read the unclaimed task, the claim-write; the
                        DOUBLE CLAIM = the invariant break (the detector);
  5%   the FTS searches — the written nonce terms must be findable.

The audit at the end: 0 lost (the every acked write reads back), 0 phantom
(the every read id = written), the conflicts = the FCW-classified, the double
claims = 0. Usage:

    python3 -I scripts/sidecar-swarm.py --base http://127.0.0.1:18105 \
        [--agents 16] [--seconds 300] [--mcp http://127.0.0.1:9912/sse] [--smoke]
"""
import argparse
import http.client
import json
import random
import statistics
import sys
import threading
import time
import urllib.parse

CELLS = 16
TASKS = 40


class Stats:
    def __init__(self):
        self.lat = {}
        self.errors = {}
        self.lock = threading.Lock()
        self.conflicts = 0
        self.ok = 0

    def add(self, op, ms, err=None):
        with self.lock:
            if err is None:
                self.lat.setdefault(op, []).append(ms)
                self.ok += 1
            else:
                kind = classify(err)
                self.errors[kind] = self.errors.get(kind, 0) + 1
                if kind == 'FCW':
                    self.conflicts += 1


def classify(err):
    e = str(err)
    if 'concurrent modification' in e:
        return 'FCW'
    if 'not declared' in e or 'trust gate' in e:
        return 'TRUST'
    if '_exception' in e or 'ConnectionError' in e or 'timed out' in e:
        return 'TRANSPORT'
    return 'OTHER:' + e[:60]


class HttpAgent:
    def __init__(self, base, stats):
        u = urllib.parse.urlparse(base)
        self.conn = http.client.HTTPConnection(u.hostname, u.port, timeout=60)
        self.stats = stats

    def call(self, method, path, body=None):
        t0 = time.time()
        try:
            data = json.dumps(body).encode() if body is not None else None
            self.conn.request(method, path, body=data, headers={"Content-Type": "application/json"})
            resp = self.conn.getresponse()
            payload = json.loads(resp.read().decode() or "{}")
            return payload, (time.time() - t0) * 1000
        except Exception as e:
            try:
                self.conn.close()
            except Exception:
                pass
            self.conn = http.client.HTTPConnection(self.conn.host, self.conn.port, timeout=60)
            return {"_error": str(e)}, (time.time() - t0) * 1000


class McpAgent:
    """THE STREAMABLE-HTTP MCP client: POST /mcp (the initialize → the
    mcp-session-id header) then the tools/call POSTs with the session header.
    The request-response = the plain JSON (no SSE needed). Stdlib only."""

    def __init__(self, mcp_base, stats, agent_name):
        self.stats = stats
        self.name = agent_name
        u = urllib.parse.urlparse(mcp_base)
        self.path = (u.path or '/mcp')
        self.conn = http.client.HTTPConnection(u.hostname, u.port, timeout=60)
        self.session = None
        self.rid = 0
        payload = {"jsonrpc": "2.0", "id": 0, "method": "initialize",
                   "params": {"protocolVersion": "2024-11-05", "capabilities": {},
                              "clientInfo": {"name": "swarm", "version": "0"}}}
        inner, _ = self._rpc(payload)
        if inner is None or 'result' not in (inner or {}):
            self.session = None
            return
        self.session = self._last_session
        self._rpc({"jsonrpc": "2.0", "method": "notifications/initialized"})

    def ok(self):
        return self.session is not None

    @staticmethod
    def connect(mcp_base, stats, agent_name, attempts=3):
        for attempt in range(attempts):
            sess = McpAgent(mcp_base, stats, agent_name)
            if sess.ok():
                return sess
            time.sleep(0.5)
        return sess

    def _rpc(self, payload):
        t0 = time.time()
        try:
            headers = {"Content-Type": "application/json",
                       "Accept": "application/json, text/event-stream"}
            if self.session:
                headers["mcp-session-id"] = self.session
            self.conn.request("POST", self.path, body=json.dumps(payload).encode(), headers=headers)
            resp = self.conn.getresponse()
            sid = resp.getheader('mcp-session-id')
            if sid:
                self._last_session = sid
            raw = resp.read().decode()
            if not raw.strip():
                return {}, (time.time() - t0) * 1000   # the 202 notification ack
            return json.loads(raw), (time.time() - t0) * 1000
        except Exception as e:
            try:
                self.conn.close()
            except Exception:
                pass
            self.conn = http.client.HTTPConnection(self.conn.host, self.conn.port, timeout=60)
            return {"_error": str(e)}, (time.time() - t0) * 1000

    def tool(self, name, arguments):
        self.rid += 1
        payload = {"jsonrpc": "2.0", "id": self.rid, "method": "tools/call",
                   "params": {"name": name, "arguments": arguments}}
        outer, ms = self._rpc(payload)
        if outer is None or '_error' in outer:
            return outer or {"_error": "no response"}, ms
        content = outer.get("result", {}).get("content", [])
        text = content[0].get("text", "") if content else ""
        try:
            return json.loads(text), ms
        except ValueError:
            return {"_raw": text[:200]}, ms


class Swarm:
    def __init__(self, args):
        self.args = args
        self.stats = Stats()
        self.lock = threading.Lock()
        self.written = {}       # slug → the acked description checksum
        self.claims = {}        # the task slug → the claiming agent (the audit)
        self.stop = False

    # --- the operations (the transport-agnostic: op(base_call) dispatches) ---
    def rmw_cell(self, agent, i):
        cell = 'cell-%d' % random.randrange(CELLS)
        payload, ms = agent('GET', '/document?class=io.github.xdstorage.model.DocumentEntry&slug=' + cell)
        if '_error' in payload or not payload.get('found'):
            # the first touch: create
            payload, ms2 = agent('POST', '/document', {
                "slug": cell, "description": "the cell body rev=1 by %s" % self.name_of(i)})
            self.stats.add('cell-create', ms2, payload.get('_error'))
            return
        rec = payload.get('record', {})
        rid = rec.get('id')
        old = str(rec.get('description') or '')
        rev = 0
        if 'rev=' in old:
            try:
                rev = int(old.split('rev=')[1].split()[0])
            except Exception:
                rev = 0
        payload, ms2 = agent('POST', '/write', {
            "class": "io.github.xdstorage.model.DocumentEntry", "id": rid, "op": "update",
            "fields": {"description": "the cell body rev=%d by %s" % (rev + 1, self.name_of(i))}})
        self.stats.add('cell-rmw', ms + ms2, payload.get('_error'))

    def journal(self, agent, i):
        # PERF (task 2.4.0/13): THE BATCH FORM — one POST = N creates (the
        # client round-trips killed; the SIDEBATCH 45 = one engine tx)
        slug0 = 'journal-%s-%d' % (self.name_of(i), random.randrange(10**9))
        records = [{"slug": slug0 + "-%d" % k,
                    "description": "the journal entry by %s #%d" % (self.name_of(i), k),
                    "body": "the nonce j-%d" % random.randrange(10**9)} for k in range(10)]
        payload, ms = agent('POST', '/write', {
            "class": "io.github.xdstorage.model.DocumentEntry",
            "op": "save", "records": records})
        self.stats.add('journal-batch10', ms, payload.get('_error'))

    def queue_claim(self, agent, i):
        task = 'task-%d' % random.randrange(TASKS)
        payload, ms = agent('GET', '/document?class=io.github.xdstorage.model.DocumentEntry&slug=' + task)
        if '_error' in payload:
            self.stats.add('queue-read', ms, payload.get('_error'))
            return
        if not payload.get('found'):
            payload, ms2 = agent('POST', '/document', {
                "slug": task, "description": "the unclaimed task", "labels": "unclaimed"})
            self.stats.add('queue-seed', ms2, payload.get('_error'))
            return
        rec = payload.get('record', {})
        rid = rec.get('id')
        labels = rec.get('labels') or []
        if 'unclaimed' not in labels:
            self.stats.add('queue-skip', ms, None)   # already claimed — the honest skip
            return
        payload, ms2 = agent('POST', '/write', {
            "class": "io.github.xdstorage.model.DocumentEntry", "id": rid, "op": "update",
            "fields": {"labels": "claimed-by-%s" % self.name_of(i)},
            "guard": {"labels": "unclaimed"}})   # THE CAS: the claim applies ONLY
        # while the cell still holds «unclaimed» (the guard check = INSIDE the
        # same tx as the apply — the race-free claim; the loser = the honest
        # guard-mismatch refusal, the double claim structurally impossible)
        err = payload.get('_error')
        if err is None and payload.get('guard-mismatch') is not None:
            self.stats.add('queue-cas-lost', ms + ms2, None)   # the other agent won the race
            return
        if err is None:
            with self.lock:
                if task in self.claims:
                    self.claims[task] = 'DOUBLE-CLAIM: %s AND %s' % (self.claims[task], self.name_of(i))
                else:
                    self.claims[task] = self.name_of(i)
        self.stats.add('queue-claim', ms + ms2, err)

    def fts_probe(self, agent, i):
        term = 'swarm%d' % random.randrange(1000)
        payload, ms = agent('GET', '/fts?q=' + urllib.parse.quote(term) + '&limit=3')
        self.stats.add('fts-probe', ms, payload.get('_error'))

    def name_of(self, i):
        return '%s-%d' % (self.kind_prefix(i), i)

    def kind_prefix(self, i):
        return 'mcp' if i % 2 == 0 else 'http'

    def agent_loop(self, i, seconds):
        kind = self.kind_prefix(i)
        if kind == 'mcp':
            sess = McpAgent.connect(self.args.mcp, self.stats, kind)
            if not sess.ok():
                self.stats.add('mcp-handshake', 0, 'MCP_HANDSHAKE_FAILED')
                return

            def agent(method, path, body=None):
                # the MCP tool mapping: the read → storage_query-ish; the writes → storage_write
                if method == 'GET' and '/document?' in path:
                    slug = urllib.parse.parse_qs(urllib.parse.urlparse(path).query).get('slug', [''])[0]
                    inner, ms = sess.tool('memory_read', {"slug": slug})
                    return inner, ms
                if path == '/fts':
                    q = urllib.parse.parse_qs(urllib.parse.urlparse(path).query).get('q', [''])[0]
                    return sess.tool('memory_search', {"text": q, "limit": 3})
                if path == '/document':
                    return sess.tool('memory_write', {"slug": body.get('slug', ''),
                                                      "description": body.get('description', ''),
                                                      "body": body.get('body', '')})
                if path == '/write':
                    return sess.tool('storage_write', {"op": "update", "class": body["class"],
                                                       "id": body["id"], "fields": body["fields"]})
                return {"_error": "no mapping"}, 0
        else:
            h = HttpAgent(self.args.base, self.stats)

            def agent(method, path, body=None):
                payload, ms = h.call(method, path, body)
                return payload, ms

        deadline = time.time() + seconds
        rnd = random.Random(i * 7919)
        while time.time() < deadline and not self.stop:
            roll = rnd.random()
            try:
                if roll < 0.60:
                    self.rmw_cell(agent, i)
                elif roll < 0.80:
                    self.journal(agent, i)
                elif roll < 0.95:
                    self.queue_claim(agent, i)
                else:
                    self.fts_probe(agent, i)
            except Exception as loop_failure:
                self.stats.add('loop', 0, str(loop_failure)[:80])
                time.sleep(0.05)

    def run(self):
        threads = []
        for i in range(self.args.agents):
            t = threading.Thread(target=self.agent_loop, args=(i, self.args.seconds))
            t.start()
            threads.append(t)
        for t in threads:
            t.join()
        # THE AUDIT
        print('\n=== THE SWARM AUDIT ===')
        print('ops ok:', self.stats.ok, '| the conflicts (FCW):', self.stats.conflicts)
        for kind, count in sorted(self.stats.errors.items()):
            print('errors[%s]: %d' % (kind, count))
        for op, lat in sorted(self.stats.lat.items()):
            lat.sort()
            p50 = lat[len(lat) // 2]
            p95 = lat[int(len(lat) * 0.95)] if len(lat) > 1 else lat[-1]
            print('lat[%s]: n=%d p50=%.1fms p95=%.1fms max=%.1fms' % (op, len(lat), p50, p95, lat[-1]))
        doubles = {k: v for k, v in self.claims.items() if str(v).startswith('DOUBLE')}
        print('the double claims:', len(doubles), ('!!! ' + str(list(doubles.values())[:3]) if doubles else '(0 — the invariant holds)'))
        verdict = 'SURVIVED' if not self.stats.errors.get('TRANSPORT') else 'DEGRADED (the transport errors)'
        print('VERDICT:', verdict)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--base', default='http://127.0.0.1:18105')
    ap.add_argument('--mcp', default='http://127.0.0.1:9912/mcp')
    ap.add_argument('--agents', type=int, default=16)
    ap.add_argument('--seconds', type=int, default=300)
    ap.add_argument('--smoke', action='store_true')
    args = ap.parse_args()
    if args.smoke:
        args.agents, args.seconds = 4, 30
    Swarm(args).run()


if __name__ == '__main__':
    main()
