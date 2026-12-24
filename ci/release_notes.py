"""Write the GitHub release body: this version's What's new notes, or its commit titles when the notes haven't changed."""

import json
import re
import subprocess
import sys
from pathlib import Path


ASSET = Path("app/src/main/assets/whats-new.json")


def git(*args):
    return subprocess.check_output(["git", *args], text=True)


def entries(previous_tag):
    current = json.loads(ASSET.read_text(encoding="utf-8"))
    if not previous_tag:
        return current
    listed = git("ls-tree", "--name-only", previous_tag, "--", str(ASSET))
    previous = json.loads(git("show", f"{previous_tag}:{ASSET}")) if listed else []
    new = [entry for entry in current if entry not in previous]
    if new:
        return new
    subjects = git("log", "--no-merges", "--format=%s", f"{previous_tag}..HEAD").splitlines()
    titles = [re.sub(r" \(#\d+\)$", "", subject) for subject in subjects]
    return [{"title": title, "body": ""} for title in dict.fromkeys(titles)] or [
        {"title": "This build uses the same source as the previous release.", "body": ""}
    ]


def main():
    previous_tag, body_path = sys.argv[1:]
    # The website's What's new page reads this heading and the bullets under it.
    bullets = [f"- **{e['title']}** — {e['body']}" if e["body"] else f"- {e['title']}" for e in entries(previous_tag)]
    Path(body_path).write_text(
        "## What's new\n\n" + "\n".join(bullets) +
        "\n\nInstall `CuttleFeed.apk` below. CuttleFeed is free software under the GPL-3.0 "
        "and is not affiliated with Bluesky Social PBC.\n",
        encoding="utf-8",
    )


if __name__ == "__main__":
    main()
