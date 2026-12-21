#!/usr/bin/env python3
"""Load and integrity test of the sidecar HTTP server (`xdstorage sidecar <folder> --write`).

Standard library only. Every write the server acknowledges is recorded and, at the end, read
back: an acknowledged write that does not read back (or reads back with another slug) is a
LOST write. Usage:

    python3 -I scripts/sidecar-load.py [--base http://127.0.0.1:18096] [--quick]

Start the sidecar WITH -Dsun.net.httpserver.nodelay=true (as scripts/xdsidecar.sh does): without
it every request pays a ~40-75 ms TCP delayed-ACK stall. The folder must declare io.github.xdstorage.model.TaskEntry (any KB base does; a fresh folder
needs one TaskEntry saved through the engine first). The run adds ~70k TaskEntry records.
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

CLASS = "TaskEntry"


class Client:
    """One keep-alive connection per worker thread."""

    def __init__(self, host, port, timeout=60):
        self.host, self.port, self.timeout = host, port, timeout
        self.conn = None

    def call(self, method, path, body=None):
        for attempt in (1, 2):
            try:
                if self.conn is None:
                    self.conn = http.client.HTTPConnection(self.host, self.port, timeout=self.timeout)
                data = None if body is None else (body if isinstance(body, bytes) else json.dumps(body).encode())
                self.conn.request(method, path, body=data, headers={"Content-Type": "application/json"})
                resp = self.conn.getresponse()
                raw = resp.read()
                try:
                    payload = json.loads(raw.decode() or "{}")
                except ValueError:
                    payload = {"_raw": raw[:200].decode(errors="replace")}
                return resp.status, payload
            except (ConnectionError, http.client.HTTPException, OSError) as e:
                self.conn = None
                if attempt == 2:
                    return -1, {"_exception": type(e).__name__ + ": " + str(e)}


class Stats:
    def __init__(self, name):
        self.name, self.lat, self.errors, self.lock = name, [], {}, threading.Lock()
        self.start = self.end = None

    def ok(self, ms):
        with self.lock:
            self.lat.append(ms)

    def err(self, key):
        with self.lock:
            self.errors[key] = self.errors.get(key, 0) + 1

    def report(self):
        n, secs = len(self.lat), (self.end - self.start)
        if n:
            q = statistics.quantiles(self.lat, n=100) if n >= 100 else [max(self.lat)] * 99
            p50, p99 = statistics.median(self.lat), q[98]
        else:
            p50 = p99 = float("nan")
        return {"phase": self.name, "ok": n, "errors": dict(self.errors), "seconds": round(secs, 2),
                "ops_per_s": round(n / secs, 1) if secs else 0, "p50_ms": round(p50, 1),
                "p99_ms": round(p99, 1), "max_ms": round(max(self.lat), 1) if n else None}


ACKED = {}  # id -> slug of every acknowledged save
ACKED_ORDER = []  # the same ids in acknowledgement order (the readers sample the recent ones)
ACKED_LOCK = threading.Lock()


def acked(i, slug):
    with ACKED_LOCK:
        ACKED[i] = slug
        ACKED_ORDER.append(i)


def save_one(cli, stats, slug):
    t = time.perf_counter()
    st, p = cli.call("POST", "/write", {"op": "save", "class": CLASS,
                                        "fields": {"slug": slug, "title": "load " + slug, "status": "OPEN"}})
    ms = (time.perf_counter() - t) * 1000
    if st == 200 and p.get("ok") and p.get("id") is not None:
        stats.ok(ms)
        acked(p["id"], slug)
    else:
        stats.err(str(st) + " " + str(p.get("error", p.get("_exception", "")))[:90])


def run_threads(n, target):
    threads = [threading.Thread(target=target, args=(w,)) for w in range(n)]
    for t in threads:
        t.start()
    for t in threads:
        t.join()


def phase_sequential(host, port, count):
    s, cli = Stats("sequential writes x%d" % count), Client(host, port)
    s.start = time.perf_counter()
    for i in range(count):
        save_one(cli, s, "seq-%d" % i)
    s.end = time.perf_counter()
    return s


def phase_parallel(host, port, workers, per_worker):
    s = Stats("parallel writes %d clients x%d" % (workers, per_worker))

    def work(w):
        cli = Client(host, port)
        for i in range(per_worker):
            save_one(cli, s, "par%d-w%d-%d" % (workers, w, i))
    s.start = time.perf_counter()
    run_threads(workers, work)
    s.end = time.perf_counter()
    return s


def phase_mixed(host, port, writers, readers, seconds):
    ws, rs = Stats("mixed: %d writers" % writers), Stats("mixed: %d readers (read-your-acked)" % readers)
    stop = time.perf_counter() + seconds

    def write(w):
        cli, i = Client(host, port), 0
        while time.perf_counter() < stop:
            save_one(cli, ws, "mix-w%d-%d" % (w, i))
            i += 1

    def read(r):
        cli, rnd = Client(host, port), random.Random(r)
        while time.perf_counter() < stop:
            with ACKED_LOCK:
                n = len(ACKED_ORDER)
                if not n:
                    continue
                i = ACKED_ORDER[rnd.randrange(max(0, n - 5000), n)]
                slug = ACKED[i]
            t = time.perf_counter()
            st, p = cli.call("GET", "/read?class=%s&id=%d" % (CLASS, i))
            ms = (time.perf_counter() - t) * 1000
            got = json.dumps(p)
            if st == 200 and slug in got:
                rs.ok(ms)
            else:
                rs.err("acked write not readable: %s %s" % (st, got[:60]))

    ws.start = rs.start = time.perf_counter()
    run_threads(writers + readers, lambda k: write(k) if k < writers else read(k))
    ws.end = rs.end = time.perf_counter()
    return [ws, rs]


def phase_batches(host, port, sizes):
    out = []
    cli = Client(host, port, timeout=600)
    for size in sizes:
        s = Stats("batch save of %d records (one request)" % size)
        records = [{"slug": "batch%d-%d" % (size, i), "title": "b", "status": "OPEN"} for i in range(size)]
        s.start = time.perf_counter()
        st, p = cli.call("POST", "/write", {"op": "save", "class": CLASS, "records": records})
        s.end = time.perf_counter()
        ids = p.get("ids") or []
        if st == 200 and p.get("ok") and len(ids) == size:
            s.ok((s.end - s.start) * 1000)
            for i, rec in zip(ids, records):
                acked(i, rec["slug"])
            s.errors["server tookMs"] = p.get("tookMs")
        else:
            s.err("%s %s" % (st, json.dumps(p)[:120]))
        out.append(s)
    return out


def phase_same_record(host, port, workers, per_worker):
    cli = Client(host, port)
    st, p = cli.call("POST", "/write", {"op": "save", "class": CLASS,
                                        "fields": {"slug": "hot-record", "title": "hot", "status": "OPEN"}})
    hot = p["id"]
    acked(hot, "hot-record")
    s = Stats("same-record updates %d clients x%d" % (workers, per_worker))

    def work(w):
        c = Client(host, port)
        for i in range(per_worker):
            t = time.perf_counter()
            code, r = c.call("POST", "/write", {"op": "update", "class": CLASS, "id": hot,
                                                "fields": {"statusNote": "w%d-%d" % (w, i)}})
            if code == 200 and r.get("ok"):
                s.ok((time.perf_counter() - t) * 1000)
            else:
                s.err("%s %s" % (code, str(r.get("error", r.get("_exception", "")))[:70]))
    s.start = time.perf_counter()
    run_threads(workers, work)
    s.end = time.perf_counter()
    return s


def phase_bad_input(host, port):
    """Malformed or invalid requests must answer a clean 4xx JSON error and leave the server healthy."""
    cli = Client(host, port)
    cases = {
        "not json": b"{not json",
        "empty body": b"",
        "unknown class": {"op": "save", "class": "NoSuchClass", "fields": {"slug": "x"}},
        "unknown op": {"op": "explode", "class": CLASS, "fields": {"slug": "x"}},
        "missing fields": {"op": "save", "class": CLASS},
        "wrong type": {"op": "save", "class": CLASS, "fields": {"slug": "t1", "status": 12345}},
        "unknown field": {"op": "save", "class": CLASS, "fields": {"slug": "t2", "noSuchField": 1}},
        "duplicate slug": {"op": "save", "class": CLASS, "fields": {"slug": "seq-0", "title": "dup"}},
        "update missing id": {"op": "update", "class": CLASS, "id": 987654321, "fields": {"title": "x"}},
        "delete missing id": {"op": "delete", "class": CLASS, "id": 987654321},
        "1 MB title": {"op": "save", "class": CLASS, "fields": {"slug": "big-title", "title": "x" * (1 << 20)}},
        "unknown route": None,
    }
    results = {}
    for name, body in cases.items():
        if body is None:
            st, p = cli.call("GET", "/no-such-route")
        else:
            st, p = cli.call("POST", "/write", body)
        if st == 200 and p.get("ok") and p.get("id") is not None:
            acked(p["id"], body["fields"]["slug"])
        results[name] = "%s %s" % (st, (p.get("error") or p.get("_exception") or ("ok" if p.get("ok") else ""))[:80])
    st, p = cli.call("GET", "/health")
    results["health afterwards"] = "%s %s" % (st, p.get("ok"))
    return results


def verify_acked(host, port, prefixes):
    """Read the whole class back through /range (200 per request, the cheap bulk read) and compare
    with the acknowledged writes: an acknowledged id missing or carrying another slug = LOST; a
    record of this run's slug families that was never acknowledged = PHANTOM (e.g. a refused batch
    that left part of its records behind)."""
    cli = Client(host, port, timeout=300)
    found, lo = {}, 1
    top = max(ACKED) if ACKED else 0
    while lo <= top + 1000:
        st, p = cli.call("GET", "/range?class=%s&from_id=%d&to_id=%d&limit=200" % (CLASS, lo, lo + 199))
        if st != 200:
            return {"error": "range %d failed: %s %s" % (lo, st, json.dumps(p)[:120])}
        for rec in p.get("records", []):
            found[rec["id"]] = rec.get("slug")
        lo += 200
    lost = [(i, s) for i, s in ACKED.items() if found.get(i) != s]
    acked_ids = set(ACKED)
    phantom = [(i, s) for i, s in found.items()
               if i not in acked_ids and s and s.startswith(prefixes)]
    return {"acknowledged": len(ACKED), "records_read_back": len(found), "lost_or_mismatched": len(lost),
            "phantom": len(phantom), "lost_examples": lost[:5], "phantom_examples": phantom[:5]}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="http://127.0.0.1:18096")
    ap.add_argument("--quick", action="store_true", help="a smaller run (~1 min)")
    ap.add_argument("--verify-only", action="store_true", help="re-read the ids saved in --acked-file")
    ap.add_argument("--acked-file", default=None, help="where to save/read the acknowledged ids (JSON)")
    a = ap.parse_args()
    u = urllib.parse.urlparse(a.base)
    host, port = u.hostname, u.port or 80
    prefixes = ("seq-", "par", "mix-", "batch", "hot-", "big-", "t1", "t2")
    if a.verify_only:
        ACKED.update({int(k): v for k, v in json.load(open(a.acked_file)).items()})
        print(json.dumps(verify_acked(host, port, prefixes), ensure_ascii=False, indent=1))
        return
    k = 4 if a.quick else 1

    def show(stats):
        for st in (stats if isinstance(stats, list) else [stats]):
            print(json.dumps(st.report(), ensure_ascii=False), flush=True)

    show(phase_sequential(host, port, 2000 // k))
    for workers in (8, 32, 128):
        show(phase_parallel(host, port, workers, (4000 // workers) // k * (2 if workers == 8 else 1)))
    show(phase_mixed(host, port, 16, 16, 20 // k))
    show(phase_batches(host, port, [100, 1000, 10000] if a.quick else [100, 1000, 10000, 50000]))
    show(phase_same_record(host, port, 32, 50 // k))
    print(json.dumps({"bad_input": phase_bad_input(host, port)}, ensure_ascii=False, indent=1), flush=True)
    result = verify_acked(host, port, prefixes)
    print(json.dumps({"integrity": result}, ensure_ascii=False, indent=1))
    if a.acked_file:
        json.dump({str(i): s for i, s in ACKED.items()}, open(a.acked_file, "w"))
    # a phantom = a write whose client timed out and which the server committed later (in-doubt):
    # reported, not failed; a LOST acknowledged write fails the run
    sys.exit(1 if result.get("error") or result["lost_or_mismatched"] else 0)


if __name__ == "__main__":
    main()
