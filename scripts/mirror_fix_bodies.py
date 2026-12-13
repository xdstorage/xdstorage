#!/usr/bin/env python3
"""
THE MIRROR BODY FIX: the task mirror (the parallel session) created some GitHub
issues with ONLY the invisible locator marker (<!-- xdstorage-task: path -->)
and lost the task content — the multiline JSON escaping defect family. This
script finds the marker-only issues and PATCHes each body to:

    the marker line (the convention stays — the locator)
    + the task markdown (the repo file, the frontmatter stripped)

The dry-run by default; the apply with --apply and the GITHUB_TOKEN env:

    GITHUB_TOKEN=ghp_... python3 scripts/mirror_fix_bodies.py --apply
"""

import glob
import json
import os
import re
import sys
import urllib.request

REPO = "xdstorage/xdstorage"
TASKS_DIR = "docs/tasks"


def api(path, token=None, data=None, method=None):
    headers = {"Accept": "application/vnd.github+json", "User-Agent": "xdstore-mirror-fix"}
    if token:
        headers["Authorization"] = "Bearer " + token
    request = urllib.request.Request("https://api.github.com" + path,
                                     data=json.dumps(data).encode() if data else None,
                                     headers=headers, method=method or ("POST" if data else "GET"))
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.loads(response.read().decode("utf-8"))


def file_body(path):
    """The task markdown without the frontmatter (the same rule as the importers)."""
    lines = open(path, encoding="utf-8").read().splitlines()
    if lines and lines[0].strip() == "---":
        lines = lines[1:]
    for i, line in enumerate(lines):
        if not line.strip() or line.lstrip().startswith("## "):
            lines = lines[:i]
            break
    raw = "\n".join(lines)
    tm = re.search(r"^title:\s*(.*?)(?=^\w+:|\Z)", raw, re.S | re.M)
    title = " ".join(tm.group(1).split()) if tm else ""
    return title, "\n".join(lines).strip()


def main():
    apply_mode = "--apply" in sys.argv
    token = os.environ.get("GITHUB_TOKEN", "")
    if apply_mode and not token:
        print("the apply needs GITHUB_TOKEN in the env")
        return

    files = {}  # the marker tail (train/n.md) → the path
    for path in sorted(glob.glob(os.path.join(TASKS_DIR, "*", "*.md"))):
        files[os.path.relpath(path).replace(os.sep, "/")] = path

    issues = api("/repos/%s/issues?state=open&per_page=50" % REPO, token=token)
    affected = []
    for issue in issues:
        body = (issue.get("body") or "").strip()
        m = re.match(r"<!--\s*xdstorage-task:\s*(\S+)\s*-->", body)
        if m and len(body) < 200:
            affected.append((issue["number"], m.group(1)))

    print("the marker-only issues:", len(affected))
    fixed = 0
    for number, task_path in affected:
        path = files.get(task_path) or files.get(task_path.lstrip("/"))
        if not path:
            print("  skip #%d — no local file for %s" % (number, task_path))
            continue
        title, content = file_body(path)
        new_body = ("<!-- xdstorage-task: %s -->\n\n%s" % (task_path, content))[:30000]
        print("  #%d ← %s (%d chars of content)%s"
              % (number, task_path, len(content), "" if apply_mode else " [the dry run]"))
        if apply_mode:
            api("/repos/%s/issues/%d" % (REPO, number), token=token,
                data={"body": new_body}, method="PATCH")
            fixed += 1
    print("fixed: %d of %d%s" % (fixed, len(affected),
                                 "" if apply_mode else " — rerun with --apply and GITHUB_TOKEN"))


if __name__ == "__main__":
    main()
