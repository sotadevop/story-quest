"""Converts the hand-written interactions (quests/interactions.toml) into
src/main/resources/data/storyquest/storyquest/interaction/interactions.json.

The file is data, so data packs can add their own interactions in the same folder.
Whether every id exists in the game is checked by /storyquest selftest (CI runs it on a real
server), because only the game knows its registries.

Usage:
  python3 tools/convert_interactions.py           write the file
  python3 tools/convert_interactions.py --check   only check that the committed file is up to date
"""

import json
import sys
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "quests" / "interactions.toml"
OUT = ROOT / "src" / "main" / "resources" / "data" / "storyquest" / "storyquest" / "interaction" / "interactions.json"
FIELDS = {"how", "tool", "target", "mob", "gives"}


def is_id(value: str, tag_ok: bool = True, wildcard_ok: bool = False) -> bool:
    if value.startswith("#"):
        value = value[1:] if tag_ok else ""
    if "*" in value and not wildcard_ok:
        return False
    return ":" in value and " " not in value


def main() -> int:
    with SOURCE.open("rb") as f:
        entries = tomllib.load(f).get("interactions", [])
    errors = []
    for n, e in enumerate(entries, 1):
        where = f"interaction {n} ({e.get('how', '')[:40]}...)"
        for key in e.keys() - FIELDS:
            errors.append(f"{where}: unknown field '{key}'")
        if not e.get("how", "").strip():
            errors.append(f"{where}: missing 'how'")
        if not any(e.get(k) for k in ("tool", "target", "mob", "gives")):
            errors.append(f"{where}: needs at least one of tool, target, mob, gives, or it shows up nowhere")
        for key in ("tool", "target"):
            if key in e and not is_id(e[key]):
                errors.append(f"{where}: {key} '{e[key]}' is not an item id or #tag")
        if "mob" in e and not is_id(e["mob"], tag_ok=False):
            errors.append(f"{where}: mob '{e['mob']}' is not an entity id")
        for g in e.get("gives", []):
            if not is_id(g, wildcard_ok=True):
                errors.append(f"{where}: gives '{g}' is not an item id, #tag or pattern")
    for msg in errors:
        print(f"ERROR: {msg}")
    if errors:
        return 1
    clean = [{k: (v.strip() if isinstance(v, str) else v) for k, v in e.items()} for e in entries]
    text = json.dumps({"interactions": clean}, indent=2, ensure_ascii=False) + "\n"
    if "--check" in sys.argv:
        if not OUT.exists() or OUT.read_text("utf-8") != text:
            print(f"OUT OF DATE: {OUT.relative_to(ROOT)}\nRun python3 tools/convert_interactions.py and commit the result.")
            return 1
        print(f"{len(entries)} interactions - up to date")
        return 0
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(text, encoding="utf-8")
    print(f"{len(entries)} interactions written")
    return 0


if __name__ == "__main__":
    sys.exit(main())
