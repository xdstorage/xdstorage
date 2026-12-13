#!/usr/bin/env python3
"""APPASKS-memory: load THIS session's (zcode-eng) memory notes into the shared
agent-memory base (/home/evgeny/xdstore-memory) through the gated sidecar write.

The source = the zcode session memory directory (the markdown + the folded
frontmatter name/description/metadata.type + the [[links]] in the text).

The rules (the owner's mission, 2026-12-12):
- APPEND-ONLY: the slugs already in the base are SKIPPED (no duplicate slugs,
  no edits of the foreign records — author=zcode-main counts as foreign);
- the tags = the type + "memory" + the slug segments >= 4 chars (excluding the
  purely numeric and the xdstore/xdstorage prefixes) + the role tag (the author);
- the created/updated pass through in one probe write; if the engine rejects
  them they stay empty (the acceptable shape);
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
import urllib.request

BASE = "http://127.0.0.1:18096"
MEMORY_DIR = "/home/evgeny/.zcode/cli/memories/projects/xdstore-260f9585b4cc5b5b/memory"
AUTHOR = "zcode-eng"
ROLE_TAG = "zcode-eng"
CLASS = "MemoryEntry"

FRONTMATTER = re.compile(r"\A---\s*\n(.*?)\n---\s*\n", re.DOTALL)


def read_note(path):
    """Returns (slug, description, type, body) from a memory markdown file."""
    text = open(path, encoding="utf-8").read()
    match = FRONTMATTER.match(text)
    description, note_type = "", "project"
    body = text
    if match:
        front = match.group(1)
        body = text[match.end():]
        desc_match = re.search(r"^description:\s*(.+?)$", front, re.MULTILINE | re.DOTALL)
        if desc_match:
            # the folded frontmatter: the description may wrap — take the first line,
            # strip the continuation lines' leading spaces
            raw = desc_match.group(1)
            end = front.find("\n", desc_match.start(1) + len(raw))
            description = re.sub(r"\s+", " ", raw).strip()
        type_match = re.search(r"type:\s*(\w+)", front)
        if type_match:
            note_type = type_match.group(1)
    slug = os.path.basename(path)[:-3]
    return slug, description, note_type, body.strip()


def note_tags(slug, note_type):
    """The importer's rule: the type + memory + the slug segments >= 4 chars,
    excluding the purely numeric and the xdstore/xdstorage prefixes + the role tag."""
    tags = {note_type, "memory", ROLE_TAG}
    for segment in slug.split("-"):
        if len(segment) >= 4 and not segment.isdigit() and segment not in ("xdstore", "xdstorage"):
            tags.add(segment)
    return sorted(tags)


def get_json(url):
    with urllib.request.urlopen(url, timeout=60) as response:
        return json.loads(response.read().decode("utf-8"))


def post_json(url, payload):
    request = urllib.request.Request(url, data=json.dumps(payload).encode("utf-8"),
                                     headers={"Content-Type": "application/json"}, method="POST")
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.loads(response.read().decode("utf-8"))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dry-run", action="store_true", help="the diff only, no writes")
    args = parser.parse_args()

    health = get_json(BASE + "/health")
    if not health.get("ok"):
        print("FATAL: the sidecar is not healthy:", health)
        return 2
    print("sidecar:", health.get("folder"), "| write:", health.get("write"))

    existing = {}
    for record in get_json(BASE + "/export?class=" + CLASS).get("records", []):
        fields = record.get("fields", record)
        existing[fields.get("slug")] = fields
    print("the base holds", len(existing), "records; the authors:",
          sorted({f.get("author") for f in existing.values()}))

    # the freshness diff: the local vs the base bodies (the report-only — the
    # append-only rule forbids touching the matched slugs)
    stale = []
    notes = []
    for path in sorted(glob.glob(os.path.join(MEMORY_DIR, "*.md"))):
        slug, description, note_type, body = read_note(path)
        if slug == "MEMORY":
            continue  # the index, not a note
        notes.append((slug, description, note_type, body))
        if slug in existing and existing[slug].get("body", "").strip() != body:
            stale.append((slug, len(existing[slug].get("body", "")), len(body)))

    to_load = [n for n in notes if n[0] not in existing]
    skipped = [n[0] for n in notes if n[0] in existing]
    print("the local notes:", len(notes), "| new to load:", len(to_load),
          "| skipped (the slug matches):", len(skipped))
    print("the STALE matches (the base = the older snapshot; NOT touched per the"
          " append-only rule):", len(stale))
    for slug, base_len, local_len in stale:
        print("   stale:", slug, "base", base_len, "vs local", local_len)

    if args.dry_run:
        print("dry-run: no writes performed")
        return 0

    # the probe write: the created/updated pass-through (the scalar fields); a
    # rejection here = the acceptable empty shape for the rest of the load
    probe_note = to_load[0] if to_load else None
    if probe_note:
        slug, description, note_type, body = probe_note
        probe = post_json(BASE + "/write", {"op": "save", "class": CLASS, "fields": {
            "slug": slug, "description": description, "type": note_type, "body": body,
            "tags": ",".join(note_tags(slug, note_type)), "author": AUTHOR,
            "status": "active", "created": "2026-12-12", "updated": "2026-12-12"}})
        print("the probe write (created/updated passed):", slug, "->",
              probe.get("ok", probe.get("id", probe)))
        to_load = to_load[1:]

    loaded, failed = [], []
    for slug, description, note_type, body in to_load:
        payload = {"op": "save", "class": CLASS, "fields": {
            "slug": slug, "description": description, "type": note_type, "body": body,
            "tags": ",".join(note_tags(slug, note_type)), "author": AUTHOR, "status": "active"}}
        try:
            post_json(BASE + "/write", payload)
            print("  loaded:", slug, "tags:", ",".join(note_tags(slug, note_type)))
            loaded.append(slug)
        except Exception as failure:  # the honest per-note failure line
            print("  FAILED:", slug, "->", failure)
            failed.append(slug)

    tags_after = get_json(BASE + "/tags?class=" + CLASS)
    print("the final counters: loaded =", len(loaded), ", failed =", len(failed),
          ", skipped =", len(skipped), "; the tags total =", tags_after.get("total"))
    mine = get_json(BASE + "/query?class=" + CLASS + "&tags=" + ROLE_TAG)
    mine_records = mine.get("records", [])
    print("the role query (tags=" + ROLE_TAG + "):", len(mine_records), "records")
    return 0 if not failed else 1


if __name__ == "__main__":
    sys.exit(main())
