"""Converts the written Discoveries entries (quests/discoveries/*.toml) into the JSON the mod loads.

One TOML file per category (structures.toml, underground.toml, biomes.toml, mobs.toml, items.toml), each with
[[entries]]. Writes src/main/resources/data/storyquest/storyquest/discovery/<file>.json.

Facts like loot, spawn biomes and recipes are NOT written here: the mod reads them from the game
data. These files only hold what a player can't get from data: explanations and advice.

Usage:
  python3 tools/convert_discoveries.py           write the files
  python3 tools/convert_discoveries.py --check   only check that the committed files are up to date
"""

import json
import sys
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "quests" / "discoveries"
OUT = ROOT / "src" / "main" / "resources" / "data" / "storyquest" / "storyquest" / "discovery"

CATEGORIES = {"structures": "structure", "underground": "feature", "biomes": "biome", "mobs": "mob", "items": "item",
              "enchantments": "enchantment", "effects": "effect"}
TEXT_FIELDS = ["what", "where", "there", "get", "todo", "dangers", "related"]
FIELDS = {"id", "name", "icon", "matches", "loot", "hint", *TEXT_FIELDS}


def quest_names() -> dict[str, set[str]]:
    """Questline title -> quest titles, to check the 'related' fields."""
    with (ROOT / "quests" / "quests.toml").open("rb") as f:
        data = tomllib.load(f)
    titles = {line["id"]: line["title"] for line in data["lines"]}
    names = {title: set() for title in titles.values()}
    for quest in data["quests"]:
        names[titles[quest["line"]]].add(quest["title"])
    return names


def check_related(text: str, names: dict[str, set[str]]) -> list[str]:
    """'Line: Quest, Quest · Line' -> problems with names that don't exist."""
    problems = []
    for part in text.split("·"):
        part = part.strip()
        # Line titles can contain ':' themselves ("Getting Started I: The First Day").
        line = max((t for t in names if part == t or part.startswith(t + ":")), key=len, default=None)
        if line is None:
            problems.append(f"unknown questline in '{part}'")
            continue
        quests = part[len(line) + 1:]
        for quest in filter(None, (q.strip() for q in quests.split(","))):
            if quest not in names[line]:
                problems.append(f"no quest '{quest}' in '{line}'")
    return problems


def main() -> int:
    check = "--check" in sys.argv
    names = quest_names()
    errors = []
    files = {}
    counts = {}
    for path in sorted(SOURCE.glob("*.toml")):
        category = CATEGORIES.get(path.stem)
        if category is None:
            errors.append(f"{path.name}: unknown file, expected one of {list(CATEGORIES)}")
            continue
        with path.open("rb") as f:
            data = tomllib.load(f)
        seen = set()
        entries = []
        for e in data.get("entries", []):
            eid = e.get("id", "?")
            for key in e.keys() - FIELDS:
                errors.append(f"{path.name} {eid}: unknown field '{key}'")
            if eid in seen:
                errors.append(f"{path.name} {eid}: duplicate id")
            seen.add(eid)
            if category in ("structure", "feature"):
                # These have no game names, so the entry provides them; structures also say what they cover.
                for required in ("name", "hint") + (("matches",) if category == "structure" else ()):
                    if not e.get(required):
                        errors.append(f"{path.name} {eid}: {path.stem} need '{required}'")
            elif category == "item" and eid.startswith("#"):
                pass  # a shared note for every item in a tag ("#minecraft:spears")
            elif ":" not in eid:
                errors.append(f"{path.name} {eid}: id must be a game id like minecraft:plains")
            for problem in check_related(e.get("related", ""), names) if e.get("related") else []:
                errors.append(f"{path.name} {eid}: related: {problem}")
            entries.append({k: (v.strip() if isinstance(v, str) else v) for k, v in e.items()})
        counts[path.stem] = len(entries)
        files[OUT / f"{path.stem}.json"] = json.dumps({"category": category, "entries": entries},
                                                      indent=2, ensure_ascii=False) + "\n"

    for msg in errors:
        print(f"ERROR: {msg}")
    if errors:
        return 1

    existing = set(OUT.glob("*.json"))
    if check:
        stale = [p for p, t in files.items() if not p.exists() or p.read_text("utf-8") != t]
        stale += list(existing - files.keys())
        for p in stale:
            print(f"OUT OF DATE: {p.relative_to(ROOT)}")
        if stale:
            print("Run python3 tools/convert_discoveries.py and commit the result.")
            return 1
    else:
        for p in existing - files.keys():
            p.unlink()
        OUT.mkdir(parents=True, exist_ok=True)
        for p, t in files.items():
            p.write_text(t, encoding="utf-8")
    print(", ".join(f"{n} {k}" for k, n in counts.items()) + (" - up to date" if check else " written"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
