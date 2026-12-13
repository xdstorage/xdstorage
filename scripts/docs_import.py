#!/usr/bin/env python3
"""
THE DOCS + SKILLS IMPORTER (the role docs estate → the shared agent base,
BY SECTIONS — the owner: «документы по секциям, списком блоков, не полным
контентом»):

  doc-<name>            — the HEADER note: the intro + the section list (the TOC);
  doc-<name>-<section>  — one BLOCK per ## heading (the body = that section's
                          markdown, capped);
  TaskLink edges        — the header → its sections (the by_from seek ON THE
                          HEADER = the block list!) + the cross-doc references
                          found in the bodies (docs/*.md → the doc headers).

The scope: docs/*.md (the top-level living docs) + .agents/skills/*/SKILL.md.
The dedupe = the slug sets from the exports (the re-run skips the loaded).
"""

import glob
import json
import os
import re
import urllib.request

SIDE = os.environ.get("SIDECAR", "http://127.0.0.1:18096")
CAP = 20000


def http_json(url, data=None):
    payload = json.dumps(data).encode("utf-8") if data is not None else None
    request = urllib.request.Request(url, data=payload,
                                     headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.loads(response.read().decode("utf-8"))


def sec_slug(heading, seen):
    s = re.sub(r"[^a-z0-9]+", "-", heading.lower()).strip("-")
    if not s:
        s = "sec"
    base, k = s, 2
    while f"{base}-{k}" in seen or s in seen:
        s = f"{base}-{k}" if k > 1 else base
        if s not in seen:
            break
        k += 1
    seen.add(s)
    return s


def split_sections(text):
    """(intro, [(heading, body)]) — the ## boundaries."""
    lines = text.splitlines()
    intro_lines, sections = [], []
    current = None
    for line in lines:
        m = re.match(r"^##\s+(.+?)\s*$", line)
        if m:
            if current:
                sections.append(current)
            current = [m.group(1), [line]]
        elif current:
            current[1].append(line)
        else:
            intro_lines.append(line)
    if current:
        sections.append(current)
    intro = "\n".join(intro_lines).strip()
    return intro, [(h, "\n".join(ls).strip()) for h, ls in sections]


def main():
    docs = []  # (name, path, text)
    for path in sorted(glob.glob("docs/*.md")):
        docs.append((os.path.basename(path)[:-3].lower(), path,
                     open(path, encoding="utf-8").read()))
    for path in sorted(glob.glob(".agents/skills/*/SKILL.md")):
        name = os.path.basename(os.path.dirname(path)).lower()
        docs.append(("skill-" + name, path, open(path, encoding="utf-8").read()))

    entries = []   # (slug, description, tags, body)
    edges = []     # (from, to, kind, toKind, note)
    doc_headers = {n for n, _, _ in docs}
    for name, path, text in docs:
        seen = set()
        intro, sections = split_sections(text)
        header = f"doc-{name}"
        toc = "\n".join(f"- doc-{name}-{sec_slug(h, set())}" for h, _ in sections)
        entries.append((header,
                        f"{path}: the document header + the section list",
                        f"doc,{name}",
                        (intro + "\n\nTHE SECTIONS (the blocks, by_from edges):\n" + toc)[:CAP]))
        seen_all = set()
        for h, body in sections:
            s = sec_slug(h, seen_all)
            slug = f"{header}-{s}"
            entries.append((slug, f"{os.path.basename(path)} § {h}", f"doc,{name}",
                            (f"## {h}\n\n{body}")[:CAP]))
            edges.append((header, slug, "RELATES_TO", "DOC",
                          "the section block of " + name))
        # the cross-doc references in the whole text
        for ref in set(re.findall(r"docs/[A-Za-z0-9./-]+\.md", text)):
            ref_name = os.path.basename(ref)[:-3].lower()
            if ref_name in doc_headers and f"doc-{ref_name}" != header:
                edges.append((header, f"doc-{ref_name}", "RELATES_TO", "DOC",
                              "references " + ref))

    print(f"parsed: {len(docs)} documents → {len(entries)} entries, "
          f"{len(edges)} edges")

    existing = {r["slug"] for r in http_json(SIDE + "/export?class=MemoryEntry")["records"]}
    existing_edges = {(r["fromSlug"], r["toSlug"], r["toSlug"]) for r in []}
    edge_keys = {(r["fromSlug"], r["toSlug"], r["kind"]) for r in
                 http_json(SIDE + "/export?class=TaskLink")["records"]}

    loaded = skipped = failed = 0
    for slug, desc, tags, body in entries:
        if slug in existing:
            skipped += 1
            continue
        fields = {"slug": slug, "description": desc, "type": "doc",
                  "tags": tags, "body": body, "author": "zcode-main", "status": "active"}
        try:
            http_json(SIDE + "/write", {"op": "save", "class": "MemoryEntry", "fields": fields})
            loaded += 1
        except Exception as e:
            failed += 1
            print(f"  FAIL {slug}: {str(e)[:80]}")

    eloaded = eskipped = efailed = 0
    for frm, to, kind, to_kind, note in edges:
        if (frm, to, kind) in edge_keys:
            eskipped += 1
            continue
        fields = {"fromSlug": frm, "toSlug": to, "toKind": to_kind, "kind": kind,
                  "author": "importer"}
        if note:
            fields["note"] = note
        try:
            http_json(SIDE + "/write", {"op": "save", "class": "TaskLink", "fields": fields})
            eloaded += 1
        except Exception as e:
            efailed += 1
            print(f"  FAIL edge {frm}→{to}: {str(e)[:80]}")

    print(f"entries: loaded {loaded}, skipped {skipped}, failed {failed}")
    print(f"edges:   loaded {eloaded}, skipped {eskipped}, failed {efailed}")


if __name__ == "__main__":
    main()
