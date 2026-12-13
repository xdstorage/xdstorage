#!/usr/bin/env python3
"""
THE TASK GRAPH IMPORTER (the docs/tasks estate → the shared agent base):

pass 1  parse docs/tasks/<train>/<n>-<name>.md — the frontmatter (title,
        labels, status), the body (the file without the frontmatter), the
        slug map (train, n) → task-<train>-<n>-<name>;
pass 2  project the EDGES from the bodies: docs/tasks/<train>/<n> → the TASK
        edges (RELATES_TO; «MOVED from …» → SUPERSEDES), docs/*.md → the DOC
        edges; the (from, to, kind) triples deduped, the self-edges skipped;
pass 3  load through the gated POST /write to the RUNNING sidecar (the seat
        holder writes; the second writer never opens the base) — the nodes
        first, the edges second; the idempotency = the slug sets from the
        exports (the re-run skips the loaded).

The statuses parse by the prefix word: open → OPEN, done/DONE → DONE, the
unknown → OPEN (honest default); the FULL status string rides in statusNote.
The enums coerce through the gated write exactly like the tm demo proved.
"""

import glob
import json
import os
import re
import sys
import urllib.request

SIDE = os.environ.get("SIDECAR", "http://127.0.0.1:18096")
DOCS = os.environ.get("TASKS_DIR", "docs/tasks")


def http_json(url, data=None):
    payload = json.dumps(data).encode("utf-8") if data is not None else None
    request = urllib.request.Request(url, data=payload,
                                     headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.loads(response.read().decode("utf-8"))


def parse_file(path):
    """The task files' frontmatter has NO closing fence: title/labels/status
    then a blank line before '## Summary' — the meta zone = the leading
    non-blank lines (the folded continuations ride along)."""
    lines = open(path, encoding="utf-8").read().splitlines()
    if lines and lines[0].strip() == "---":
        lines = lines[1:]
    meta_lines, body = lines, ""
    for i, line in enumerate(lines):
        if not line.strip() or line.lstrip().startswith("## "):
            meta_lines, body = lines[:i], "\n".join(lines[i:]).strip()
            break
    raw = "\n".join(meta_lines)
    meta = {}
    tm = re.search(r"^title:\s*(.*?)(?=^\w+:|\Z)", raw, re.S | re.M)
    if tm:
        meta["title"] = " ".join(tm.group(1).split())
    sm = re.search(r"^status:\s*(.*?)(?=^\w+:|\Z)", raw, re.S | re.M)
    if sm:
        meta["status"] = " ".join(sm.group(1).split())
    lm = re.search(r"^labels:\s*\[(.*?)\]", raw, re.S)
    if lm:
        meta["labels"] = [x.strip() for x in lm.group(1).split(",") if x.strip()]
    return meta, body


def parse_status(status_text):
    prefix = status_text.split("(")[0].strip().strip('"').lower()
    if prefix.startswith("done"):
        return "DONE"
    if prefix.startswith("open"):
        return "OPEN"
    if prefix.startswith("archived"):
        return "ARCHIVED"
    return "OPEN"


def main():
    files = sorted(glob.glob(os.path.join(DOCS, "*", "*.md")))
    slug_of = {}   # (train, int(n)) → slug
    parsed = []    # (path, train, n, name, meta, body)
    for path in files:
        train = os.path.basename(os.path.dirname(path))
        base = os.path.basename(path)[:-3]
        m = re.match(r"^(\d+)-(.+)$", base)
        if not m:
            print("  skip (no n-name shape):", path)
            continue
        n, name = m.group(1), m.group(2)
        slug = f"task-{train}-{n}-{name}"
        slug_of[(train, int(n))] = slug
        parsed.append((path, train, n, name, slug) + parse_file(path))

    edges = {}   # (from, to, kind) → {toKind, note}
    for path, train, n, name, slug, meta, body in parsed:
        # the MOVED-from fact lives in the STATUS provenance (the body keeps the prose)
        moved_zone = body + " " + meta.get("status", "")
        for m in re.finditer(r"docs/tasks/(\d+\.\d+\.\d+)/(\d+)", body):
            key = (m.group(1), int(m.group(2)))
            # the moved-away tasks have no file under the old train — the nameless
            # historical handle keeps the trail (the redirect-note convention)
            target = slug_of.get(key) or f"task-{key[0]}-{key[1]}"
            if target != slug:
                edges[(slug, target, "RELATES_TO")] = {"toKind": "TASK", "note": None}
        for m in re.finditer(r"MOVED from (\d+\.\d+\.\d+)/(\d+)", moved_zone):
            key = (m.group(1), int(m.group(2)))
            target = slug_of.get(key) or f"task-{key[0]}-{key[1]}"
            if target != slug:
                edges[(slug, target, "SUPERSEDES")] = {
                    "toKind": "TASK", "note": f"MOVED from {key[0]}/{key[1]}"}
        for m in set(re.findall(r"docs/[A-Za-z0-9./-]+\.md", body)):
            if (slug, m, "RELATES_TO") not in edges:
                edges[(slug, m, "RELATES_TO")] = {"toKind": "DOC", "note": None}

    print(f"pass 1: {len(parsed)} tasks parsed, {len(slug_of)} slugs mapped")
    print(f"pass 2: {len(edges)} unique edges "
          f"({sum(1 for e in edges.values() if e['toKind'] == 'TASK')} task, "
          f"{sum(1 for e in edges.values() if e['toKind'] == 'DOC')} doc)")

    existing_nodes = {r["slug"] for r in
                      http_json(SIDE + "/export?class=TaskEntry")["records"]}
    node_ids = {r["slug"]: r["id"] for r in
                http_json(SIDE + "/export?class=TaskEntry")["records"]}
    existing_edges = {(r["fromSlug"], r["toSlug"], r["kind"]) for r in
                      http_json(SIDE + "/export?class=TaskLink")["records"]}

    loaded = updated = failed = 0
    for path, train, n, name, slug, meta, body in parsed:
        status_text = meta.get("status", "open")
        fields = {"slug": slug, "train": train,
                  "title": re.sub(r"^(\[[^\]]+\]\s*)+", "", meta.get("title", name)),
                  "body": body[:20000], "status": parse_status(status_text),
                  "statusNote": status_text[:2000],
                  "labels": ",".join(meta.get("labels", [])),
                  "author": "zcode-main"}
        op = "update" if slug in existing_nodes else "save"
        try:
            result = http_json(SIDE + "/write",
                               {"op": op, "class": "TaskEntry",
                                **({"id": node_ids[slug]} if op == "update" else {}),
                                "fields": fields})
            if op == "update":
                updated += 1
            else:
                loaded += 1
        except Exception as e:
            failed += 1
            print(f"  FAIL node {slug}: {str(e)[:90]}")

    eloaded = eskipped = efailed = 0
    for (frm, to, kind), payload in sorted(edges.items()):
        if (frm, to, kind) in existing_edges:
            eskipped += 1
            continue
        fields = {"fromSlug": frm, "toSlug": to, "toKind": payload["toKind"],
                  "kind": kind, "author": "importer"}
        if payload["note"]:
            fields["note"] = payload["note"]
        try:
            http_json(SIDE + "/write", {"op": "save", "class": "TaskLink", "fields": fields})
            eloaded += 1
        except Exception as e:
            efailed += 1
            print(f"  FAIL edge {frm} → {to} ({kind}): {str(e)[:90]}")

    print(f"nodes: loaded {loaded}, updated {updated}, failed {failed}")
    print(f"edges: loaded {eloaded}, skipped {eskipped}, failed {efailed}")


if __name__ == "__main__":
    main()
