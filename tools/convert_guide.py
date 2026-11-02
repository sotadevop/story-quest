"""Converts the Guide tab topics (quests/guide.toml) into src/main/resources/assets/storyquest/guide.json.

Usage:
  python3 tools/convert_guide.py           write the file
  python3 tools/convert_guide.py --check   only check that the committed file is up to date
"""

import json
import sys
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "quests" / "guide.toml"
QUESTS = ROOT / "quests" / "quests.toml"
OUT = ROOT / "src" / "main" / "resources" / "assets" / "storyquest" / "guide.json"
FIELDS = {"id", "title", "icon", "text", "related"}


def main() -> int:
    with SOURCE.open("rb") as f:
        topics = tomllib.load(f).get("topics", [])
    with QUESTS.open("rb") as f:
        line_titles = {l["title"] for l in tomllib.load(f).get("lines", [])}
    errors = []
    seen = set()
    for t in topics:
        tid = t.get("id", "?")
        for key in t.keys() - FIELDS:
            errors.append(f"{tid}: unknown field '{key}'")
        for key in ("id", "title", "icon", "text"):
            if not t.get(key):
                errors.append(f"{tid}: missing '{key}'")
        if tid in seen:
            errors.append(f"{tid}: duplicate id")
        seen.add(tid)
        if t.get("related") and t["related"] not in line_titles:
            errors.append(f"{tid}: related = '{t['related']}' is not a questline title")
    for msg in errors:
        print(f"ERROR: {msg}")
    if errors:
        return 1
    text = json.dumps({"topics": [{k: (v.strip() if isinstance(v, str) else v) for k, v in t.items()} for t in topics]},
                      indent=2, ensure_ascii=False) + "\n"
    if "--check" in sys.argv:
        if not OUT.exists() or OUT.read_text("utf-8") != text:
            print(f"OUT OF DATE: {OUT.relative_to(ROOT)}\nRun python3 tools/convert_guide.py and commit the result.")
            return 1
        print(f"{len(topics)} guide topics - up to date")
        return 0
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(text, encoding="utf-8")
    print(f"{len(topics)} guide topics written")
    return 0


if __name__ == "__main__":
    sys.exit(main())
