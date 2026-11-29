"""Converts quests/quests.toml into the JSON files StoryQuest loads.

Writes:
  src/main/resources/data/storyquest/storyquest/questline/<line id>.json   one file per questline
  src/main/resources/data/storyquest/tags/item/<name>.json                  item tags from [tags]
  src/main/resources/data/storyquest/advancement/event/<quest id>.json     one per "event" goal

Event goals are detected by a hidden advancement (no "display", so it never shows up in the
advancement screen or as a toast). That reuses Minecraft's own trigger system instead of
re-implementing triggers like slept_in_bed in the mod.

Usage:
  python3 tools/convert_quests.py           write the files
  python3 tools/convert_quests.py --check   only check that the committed files are up to date (used by CI)

Requires Python 3.11+ (tomllib). No other dependencies.
"""

import json
import sys
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "quests" / "quests.toml"
DATA = ROOT / "src" / "main" / "resources" / "data" / "storyquest"
LINE_DIR = DATA / "storyquest" / "questline"
TAG_DIR = DATA / "tags" / "item"
EVENT_DIR = DATA / "advancement" / "event"

GOAL_KEYS = ("items", "stat", "location", "event", "advancement", "level", "riding", "near", "discovered", "action")
# Goals where the player has to go somewhere or meet something; these should get a "where" hint.
ACTIONS = {"full_charge_hit", "critical_hit", "block_hit", "sweep_hit", "full_bow_hit"}
FIND_GOALS = ("location", "riding", "near", "discovered")
LINE_KEYS = {"id", "group", "title", "icon", "description", "requires", "requires_mod"}
QUEST_KEYS = {"id", "line", "kind", "title", "short", "long", "icon", "requires", "where", "warning",
              "recommended_before", "milestone", "event_conditions", "needs", *GOAL_KEYS}


class Problems:
    def __init__(self):
        self.errors: list[str] = []
        self.notes: list[str] = []

    def error(self, msg: str):
        self.errors.append(msg)

    def note(self, msg: str):
        self.notes.append(msg)


def convert_goal(q: dict, p: Problems) -> dict | None:
    present = [k for k in GOAL_KEYS if k in q]
    if len(present) != 1:
        p.error(f"quest {q['id']}: needs exactly one goal, found {present or 'none'}")
        return None
    kind = present[0]
    value = q[kind]

    if kind == "items":
        return {"type": "items", "items": [{"item": e["item"], "count": e.get("count", 1)} for e in value]}
    if kind == "stat":
        return {"type": "stat", "stat": value["type"], "ids": value["ids"], "count": value.get("count", 1)}
    if kind == "location":
        goal = {"type": "location"}
        for src, dst in (("dimension", "dimension"), ("y_below", "y_below"), ("y_above", "y_above"),
                         ("structures", "structure"), ("biomes", "biome")):
            if src in value:
                goal[dst] = value[src]
        return goal
    if kind == "event":
        # The trigger itself lives in the generated hidden advancement (see module docstring).
        return {"type": "event", "trigger": value}
    if kind == "advancement":
        return {"type": "advancement", "advancement": value}
    if kind == "level":
        return {"type": "level", "level": value}
    if kind == "riding":
        return {"type": "riding", "entity": value}
    if kind == "discovered":
        # Discoveries keys like "feature/dungeon", one or a list (any of them counts); checked in build().
        return {"type": "discovered", "keys": value if isinstance(value, list) else [value]}
    if kind == "action":
        # A fighting move the mod counts itself (CombatStats.ACTIONS).
        if value.get("type") not in ACTIONS:
            p.error(f"quest {q['id']}: action type must be one of {sorted(ACTIONS)}")
        return {"type": "action", "action": value.get("type"), "count": value.get("count", 1)}
    if kind == "near":
        goal = {"type": "near", "entity": value["entity"], "distance": value.get("distance", 8)}
        for key in ("baby", "profession"):
            if key in value:
                goal[key] = value[key]
        return goal
    return None


def discovery_keys() -> set[str]:
    """Keys of the written Discoveries entries (quests/discoveries/*.toml), e.g. "feature/dungeon"."""
    categories = {"structures": "structure", "underground": "feature", "biomes": "biome", "mobs": "mob",
                  "items": "item"}
    keys = set()
    for name, category in categories.items():
        path = ROOT / "quests" / "discoveries" / f"{name}.toml"
        if path.exists():
            with path.open("rb") as f:
                keys.update(f"{category}/{e['id']}" for e in tomllib.load(f).get("entries", []))
    return keys


def build(book: dict) -> tuple[dict[Path, str], Problems]:
    p = Problems()
    groups = book.get("book", {}).get("groups", [])
    lines = book.get("lines", [])
    quests = book.get("quests", [])

    line_ids = [l["id"] for l in lines]
    quest_by_id: dict[str, dict] = {}
    for q in quests:
        if q["id"] in quest_by_id:
            p.error(f"quest {q['id']}: duplicate id")
        quest_by_id[q["id"]] = q

    for l in lines:
        for key in l.keys() - LINE_KEYS:
            p.error(f"line {l['id']}: unknown field '{key}'")
        if l.get("group") not in groups:
            p.error(f"line {l['id']}: group '{l.get('group')}' is not listed in [book] groups")
        for r in l.get("requires", []):
            if r not in quest_by_id:
                p.error(f"line {l['id']}: requires unknown quest '{r}'")

    for q in quests:
        qid = q["id"]
        for key in q.keys() - QUEST_KEYS:
            p.error(f"quest {qid}: unknown field '{key}'")
        if q.get("line") not in line_ids:
            p.error(f"quest {qid}: unknown line '{q.get('line')}'")
        if q.get("kind") not in ("main", "side"):
            p.error(f"quest {qid}: kind must be 'main' or 'side'")
        for r in q.get("requires", []):
            if r not in quest_by_id:
                p.error(f"quest {qid}: requires unknown quest '{r}'")
        rb = q.get("recommended_before")
        if rb is not None:
            if q.get("kind") != "side":
                p.error(f"quest {qid}: recommended_before only makes sense on side quests")
            if rb not in quest_by_id or quest_by_id[rb]["kind"] != "main":
                p.error(f"quest {qid}: recommended_before must name a main quest, got '{rb}'")
        for n in q.get("needs", []):
            if set(n) != {"item", "label"}:
                p.error(f"quest {qid}: each need is {{item = ..., label = ...}}, got {n}")
            elif n["item"].startswith("#storyquest:") and n["item"][len("#storyquest:"):] not in book.get("tags", {}):
                p.error(f"quest {qid}: need uses unknown tag {n['item']}")
        for key in ([q["discovered"]] if isinstance(q.get("discovered"), str) else q.get("discovered", [])):
            category = key.split("/", 1)[0]
            # Enchantments and effects come from the game registries; written entries are checked here.
            if category not in ("enchantment", "effect", "biome", "mob", "item") and key not in discovery_keys():
                p.error(f"quest {qid}: discovered = '{key}' is not a Discoveries entry")
        if any(k in q for k in FIND_GOALS) and not q.get("where"):
            p.note(f"{qid} ({q['title']})")

    # Requirement cycles would leave quests locked forever.
    state: dict[str, int] = {}

    def visit(qid: str, path: list[str]):
        if state.get(qid) == 2:
            return
        if state.get(qid) == 1:
            p.error("requirement cycle: " + " -> ".join(path + [qid]))
            return
        state[qid] = 1
        for r in quest_by_id[qid].get("requires", []):
            if r in quest_by_id:
                visit(r, path + [qid])
        state[qid] = 2

    for qid in quest_by_id:
        visit(qid, [])

    files: dict[Path, str] = {}
    for order, l in enumerate(lines):
        out_quests = []
        for q in (q for q in quests if q.get("line") == l["id"]):
            goal = convert_goal(q, p)
            entry = {
                "id": q["id"],
                "kind": q["kind"],
                "title": q["title"],
                "icon": q["icon"],
                "short": q["short"],
                "text": q["long"],
            }
            for key in ("requires", "where", "warning", "recommended_before"):
                if q.get(key):
                    entry[key] = q[key]
            if q.get("milestone"):
                entry["milestone"] = True
            if q.get("needs"):
                entry["needs"] = [{"item": n["item"], "label": n["label"]} for n in q["needs"]]
            entry["goal"] = goal
            out_quests.append(entry)
        line_json = {
            "title": l["title"],
            "description": l["description"],
            "group": l["group"],
            "icon": l["icon"],
            "order": order,
            "requires": l.get("requires", []),
            "quests": out_quests,
        }
        if l.get("requires_mod"):
            line_json["requires_mod"] = l["requires_mod"]  # only loaded when that mod is installed
        files[LINE_DIR / f"{l['id']}.json"] = json.dumps(line_json, indent=2, ensure_ascii=False) + "\n"

    for q in quests:
        if "event" in q:
            criterion = {"trigger": q["event"]}
            if "event_conditions" in q:
                criterion["conditions"] = q["event_conditions"]
            files[EVENT_DIR / f"{q['id']}.json"] = json.dumps({"criteria": {"done": criterion}}, indent=2) + "\n"

    for name, entries in book.get("tags", {}).items():
        values = [{"id": e[1:], "required": False} if e.startswith("?") else e for e in entries]
        files[TAG_DIR / f"{name}.json"] = json.dumps({"values": values}, indent=2) + "\n"

    return files, p


def main() -> int:
    check = "--check" in sys.argv
    with SOURCE.open("rb") as f:
        book = tomllib.load(f)
    files, p = build(book)

    for msg in p.errors:
        print(f"ERROR: {msg}")
    if p.errors:
        print(f"{len(p.errors)} error(s), nothing written.")
        return 1

    existing = set(LINE_DIR.glob("*.json")) | set(TAG_DIR.glob("*.json")) | set(EVENT_DIR.glob("*.json"))
    if check:
        stale = [path for path, text in files.items() if not path.exists() or path.read_text("utf-8") != text]
        stale += [path for path in existing - files.keys()]
        for path in stale:
            print(f"OUT OF DATE: {path.relative_to(ROOT)}")
        if stale:
            print("Run python3 tools/convert_quests.py and commit the result.")
            return 1
    else:
        for path in existing - files.keys():
            path.unlink()
        for path, text in files.items():
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8")

    quest_count = sum(len(json.loads(t).get("quests", [])) for path, t in files.items() if path.parent == LINE_DIR)
    print(f"{len(book.get('lines', []))} questlines, {quest_count} quests, {len(book.get('tags', {}))} tags"
          + (" - up to date" if check else " written"))
    if p.notes:
        print(f"{len(p.notes)} find-type quest(s) without a 'where' hint yet:")
        for msg in p.notes:
            print(f"  {msg}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
