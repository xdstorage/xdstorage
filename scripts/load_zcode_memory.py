#!/usr/bin/env python3
"""APPASKS-memory: load THIS session's (zcode-eng) memory notes into the shared
agent-memory base (/home/evgeny/xdstore-kb) through the gated sidecar write.

83 AUDIT2 rewrite (2026-12-21): the old version wrote the dead MemoryEntry class
and read /export (403 on the honest sidecars). Now: the KB model DocumentEntry
through the doc routes — POST /document (the body = paragraphs[0], the FTS embeds,
created/updated set) + POST /doc-update (the labels csv) + GET /query by_slug for
the dedupe (the export = not needed).

The rules (the owner's mission, 2026-12-12; unchanged):
- APPEND-ONLY: the slugs already in the base are SKIPPED;
- the tags = the type + "memory" + the slug segments >= 4 chars + the role tag;
- the honest per-note output + the final counters.

Usage:
  python3 scripts/load_zcode_memory.py            # the load (the idempotent)
  python3 scripts/load_zcode_memory.py --dry-run  # the diff only, no writes
"""

import argparse
import glob
import json
import os
import re
import sys
import urllib.parse
import urllib.request

BASE = "http://127.0.0.1:18096"
MEMORY_DIR = "/home/evgeny/.zcode/cli/memories/projects/xdstore-260f9585b4cc5b5b/memory"
AUTHOR = "zcode-eng"
ROLE_TAG = "zcode-eng"
DOCS = "DocumentEntry"

FRONTMATTER = re.compile(r"\A---\s*\n(.*?)\n---\s*\n", re.DOTALL)


def read_note(path):
    text = open(path, encoding="utf-8").read()
    match = FRONTMATTER.match(text)
    description, body = "", text
    if match:
        front = match.group(1)
        body = text[match.end():]
        desc_match = re.search(r"^description:\s*(.+?)$", front, re.MULTILINE | re.DOTALL)
        if desc_match:
            description = re.sub(r"\s+", " ", desc_match.group(1)).strip()
    slug = os.path.basename(path)[:-3]
    return slug, description, body.strip()


def note_labels(slug, note_type="NOTE"):
    labels = {"note", "memory", ROLE_TAG}
    for segment in slug.split("-"):
        if len(segment) >= 4 and not segment.isdigit() and segment not in ("xdstore", "xdstorage"):
            labels.add(segment)
    return sorted(labels)


def get_json(url):
    with urllib.request.urlopen(url, timeout=60) as response:
        return json.loads(response.read().decode("utf-8"))


def post_json(url, payload):
    request = urllib.request.Request(url, data=json.dumps(payload).encode("utf-8"),
                                     headers={"Content-Type": "application/json"}, method="POST")
    with urllib.request.urlopen(request, timeout=120) as response:
        return json.loads(response.read().decode("utf-8"))


def slug_exists(slug):
    q = BASE + "/query?class=" + DOCS + "&index=by_slug&op=EQUALS&value=" + urllib.parse.quote(slug)
    return bool(get_json(q).get("records"))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dry-run", action="store_true", help="the diff only, no writes")
    args = parser.parse_args()

    health = get_json(BASE + "/health")
    if not health.get("ok"):
        print("FATAL: the sidecar is not healthy:", health)
        return 2
    print("sidecar:", health.get("folder"), "| write:", health.get("write"))

    notes = []
    for path in sorted(glob.glob(os.path.join(MEMORY_DIR, "*.md"))):
        slug, description, body = read_note(path)
        if slug == "MEMORY":
            continue  # the index, not a note
        notes.append((slug, description, body))

    to_load = [n for n in notes if not slug_exists(n[0])]
    skipped = [n[0] for n in notes if slug_exists(n[0])]
    print("the local notes:", len(notes), "| new to load:", len(to_load),
          "| skipped (the slug matches):", len(skipped))

    if args.dry_run:
        for slug, _, _ in to_load:
            print("   would load:", slug)
        print("dry-run: no writes performed")
        return 0

    loaded, failed = [], []
    for slug, description, body in to_load:
        try:
            # 83 AUDIT2: the doc route — the body = paragraphs[0], the FTS embeds,
            # created/updated set by the route (the 78 round); NOTE = the memory notes
            # are notes (the DocumentType enum has no project/feedback/user/reference)
            r = post_json(BASE + "/document", {
                "project": {"id": "common", "name": "common"},
                "slug": slug, "type": "NOTE", "title": slug,
                "description": description[:300], "author": AUTHOR, "body": body})
            if not r.get("ok"):
                raise RuntimeError(str(r)[:200])
            post_json(BASE + "/doc-update", {"slug": slug,
                                             "add_labels": ",".join(note_labels(slug))})
            print("  loaded:", slug, "labels:", ",".join(note_labels(slug)))
            loaded.append(slug)
        except Exception as failure:  # the honest per-note failure line
            print("  FAILED:", slug, "->", str(failure)[:160])
            failed.append(slug)

    tags_after = get_json(BASE + "/tags?class=" + DOCS + "&min_count=1")
    print("the final counters: loaded =", len(loaded), ", failed =", len(failed),
          ", skipped =", len(skipped), "; the distinct labels =",
          tags_after.get("distinct_labels"))
    mine = get_json(BASE + "/query?class=" + DOCS +
                    "&index=by_labels&op=EQUALS&value=" + urllib.parse.quote(ROLE_TAG))
    print("the role query (by_labels=" + ROLE_TAG + "):",
          len(mine.get("records", [])), "records")
    return 0 if not failed else 1


if __name__ == "__main__":
    sys.exit(main())
