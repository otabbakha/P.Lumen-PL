#!/usr/bin/env python3
"""Change list for the release and beta notes: one line per change since the last release.

Usage: python3 tools/release_notes.py <last-tag>
Only the main line counts (--first-parent): a merged pull request gives one line, its title
(the line after "Merge pull request …"), not each of its commits. Changes that mean nothing to
app users are left out: commits that only touch README, images, docs, CI or these release tools,
and titles starting with CI, README or Docs.
"""
import re
import subprocess
import sys

last = sys.argv[1]
# Without that tag (no release yet), the whole history counts.
known = subprocess.run(["git", "rev-parse", "--verify", "--quiet", f"{last}^{{commit}}"], capture_output=True).returncode == 0
span = f"{last}..HEAD" if known else "HEAD"
log = subprocess.run(["git", "log", "--first-parent", "--format=%x00%H%n%s%n%b", span], capture_output=True, text=True, check=True).stdout
# Not user-facing: "CI: …", "README …", "Docs: …" and similar.
internal = re.compile(r"^(ci|readme|docs?)\b", re.IGNORECASE)
NOT_APP = ("README", "images/", "docs/", ".github/", "tools/release_notes.py", "tools/check_signature.py")


def app_change(commit: str) -> bool:
    """True if the commit touches anything besides README, images, docs, CI and release tools."""
    files = subprocess.run(["git", "diff-tree", "--no-commit-id", "--name-only", "-r", f"{commit}^1", commit],
                           capture_output=True, text=True).stdout.splitlines()
    return not files or any(not f.startswith(NOT_APP) for f in files)


lines, seen = [], set()
for entry in log.split("\x00")[1:]:
    parts = [p.strip() for p in entry.strip().splitlines()]
    if not parts:
        continue
    commit, subject = parts[0], (parts[1] if len(parts) > 1 else "")
    parts = parts[1:]
    if subject.startswith("Merge pull request"):
        subject = next((p for p in parts[1:] if p), "")
    elif subject.startswith("Merge "):
        continue
    if not subject or subject.lower().startswith("wip") or internal.match(subject) or subject in seen:
        continue
    if not app_change(commit):
        continue
    seen.add(subject)
    lines.append(f"- {subject}")
print(f"Changes since {last.lstrip('v')}:\n")
print("\n".join(lines[:40]))
