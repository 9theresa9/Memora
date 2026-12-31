"""Check changes to contracts, at the PR boundary and after a push. No network access."""
from pathlib import Path
import json
import os
import re
import subprocess
import sys


def git(*args):
    return subprocess.check_output(["git", *args])


def check(base, head):
    # Disabling rename detection also checks the removed source of a move.
    changed = git("diff", "--no-renames", "--name-only", "-z", base, head).split(b"\0")
    for raw in filter(None, changed):
        name = os.fsdecode(raw)
        if name != "API.md" and not re.fullmatch(r"contracts/[A-Za-z0-9_.-]+\.json", name):
            raise SystemExit(f"Outside contracts scope: {name!r}")
        entry = git("ls-tree", head, "--", name)
        if entry and not entry.startswith(b"100644 blob "):
            raise SystemExit(f"Only regular non-executable files allowed: {name!r}")
        if name.endswith(".json") and entry:
            json.loads(git("show", head + ":" + name))
        print("Contract change:", name)
    for required in ("API.md", "contracts/api-routes.json", "contracts/photo-roundtrip.json"):
        if not git("ls-tree", head, "--", required):
            raise SystemExit("Missing shared resource: " + required)


def event_scope():
    event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())
    if "pull_request" in event:
        pr = event["pull_request"]
        if pr["base"]["ref"] != "contracts" and pr["head"]["ref"] != "contracts":
            print("Regular integration PR")
            return
        head = pr["head"]["sha"]
        base = git("merge-base", pr["base"]["sha"], head).decode().strip()
    else:
        if event["ref"] != "refs/heads/contracts" or event.get("deleted"):
            print("No contracts push")
            return
        base, head = event["before"], event["after"]
        if set(base) == {"0"}:
            base = git("merge-base", "origin/develop", head).decode().strip()
        if subprocess.run(["git", "merge-base", "--is-ancestor", base, head]).returncode:
            raise SystemExit("Expected fast-forward on contracts")
        # The only whole-tree refresh allowed is an already integrated develop snapshot.
        if git("rev-parse", "origin/develop").decode().strip() == head:
            print("Aligned with develop at", head)
            return
    check(base, head)


if __name__ == "__main__":
    if len(sys.argv) == 3:
        check(sys.argv[1], sys.argv[2])
    else:
        event_scope()
