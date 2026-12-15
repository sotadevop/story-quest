# StoryQuest

Guided main and side quests with a journal and tracker. Every quest explains what to do and how, from your first
log to the Ender Dragon. Mod for Minecraft: Java Edition.

## Requirements

- Minecraft: Java Edition 26.3
- Fabric Loader 0.19.5 or newer and Fabric API

## Install

1. Download the jar from the [latest release](../../releases/latest).
2. Put it into the `mods` folder together with [Fabric API](https://modrinth.com/mod/fabric-api).

In multiplayer, both the server and every client need it.

## Features

### Quests

- **257 quests in 28 questlines** (232 main quests, 25 side quests), from your first log to the Ender Dragon:
  - Beginnings: Getting Started, The Iron Age.
  - Life: Animals, Plants, Farms, Home and Decoration, Villages and Trading, Mounts and Riders.
  - Adventure: Monster Hunter, Explorer, Wind and Mace, The Sniffer.
  - Crafting: The Copper Age, Smithing and Trims, Redstone, Enchanting.
  - Underground: Underground Wonders, The Deep Dark.
  - Ocean: The Deep Ocean.
  - Nether: The Nether, Brewing, Netherite, The Wither.
  - The End: The End.
  - Kingdom (only with [KingdomQuest](https://github.com/sotadevop/kingdom-quest)): Rise of a Kingdom, Walls and
    Guards, Life in the Kingdom, The Wider Realm.
- **Every quest explains how,** in plain steps: where to find things, which tool you need, and warnings before
  dangerous ones.
- **Many kinds of goals:** collect items, reach a place or structure, ride a mob, get close to a mob, reach a level,
  use or craft something, and vanilla advancements.
- **Combat lessons:** the mod counts fully charged hits, critical hits, sweep attacks, shield blocks and fully
  drawn bow shots itself, so Monster Hunter can teach them.
- **Quests unlock step by step:** follow-ups stay hidden until you are ready, the next one shows as "???". Turn
  "Show all quests" on to see everything at once.
- **Fair in Creative:** quests don't count in Creative or Spectator mode.

### Tracker

- **Your next main quest on screen,** with live progress (2/3), plus one recommended side quest.
- **Checklist per item:** wheat 1/1, carrot 0/1, so you see exactly what is missing.
- **Missing tools:** shows when you don't carry what a quest needs (a pickaxe strong enough, shears, a bottle).
- **Pin any quest** from the journal to the tracker.
- **"Quest complete!" popup** in the vanilla advancement style.

### Quest journal (`J`)

- **Quests tab:** every questline as an indented list or a map of how quests lead into each other, with a search
  box across all questlines.
- **Discoveries tab:** structures, biomes, underground features, mobs, items, enchantments and effects you have
  found (over 320 entries), each with a written guide and facts read from the game itself: loot sorted by chance,
  mob drops, recipes, spawn biomes, where blocks generate, light levels. A "New discovery!" popup tells you when you
  find something.
- **Search by what things do:** type "light sources" or "food" to list items by light level or how filling they are,
  items from other mods included.
- **Locate nearest** (optional, off by default): finds the closest structure or biome, like `/locate`.
- **Links in both directions:** a quest links to the items, mobs and places it is about, and each Discoveries entry
  lists the quests that belong to it.
- **Guide tab:** 14 topics on how the game works, such as combat timing, hunger and healing, light and monster
  spawning, villager trading, enchanting, copper ageing, getting your things back after dying and elytra flight.
- **Things you did before installing count:** past kills, crafted items, visited biomes and found structures are
  unlocked from the game's own records.

### Story start

- **A new single-player world opens with a black screen** that slowly fades in on your spawn point. Nothing in the
  world is changed. It can be switched off.

### Settings

- **Options > "StoryQuest..."** (or Mods > StoryQuest > Configure with Mod Menu): show or hide the tracker, modern
  (rounded) or vanilla (square) look, light, dark or automatic theme (follows dark resource packs), list or map
  view, locate nearest, show all quests. Saved in `config/storyquest.json`.
- **Server settings** in `config/storyquest-server.json`: allow locate nearest, play the story start.
- **Works with other mods:** items in a backpack or extra equipment slots (such as
  [SotaTweaks](https://github.com/sotadevop/sota-tweaks)) count for quests.

### Commands

- `/storyquest progress` lists your progress in chat.
- With cheats on: `/storyquest reset quests|discoveries|all`, `/storyquest unlockall` and
  `/storyquest complete <quest>` for testing.

## Releasing

Change `mod_version` in `gradle.properties`, update `.github/release-notes.md`, push, then Actions > Release > Run workflow. It builds the jar, tags `v<version>` and publishes the GitHub release.

## Editing quests

Quests are written in `quests/quests.toml`. After a change, run `python3 tools/convert_quests.py` (Python 3.11+) and commit the regenerated files under `src/main/resources/data/`. CI fails if they are out of date. In game, `/reload` picks up changed quest files and `/storyquest info` lists what was loaded.

## Editing discoveries

The written Discoveries entries are in `quests/discoveries/` (`structures.toml`, `underground.toml`, `biomes.toml`, `mobs.toml`, `items.toml`). After a change, run `python3 tools/convert_discoveries.py` and commit the regenerated files under `src/main/resources/data/storyquest/storyquest/discovery/`. The script checks field names and that every "related" quest exists. Loot, drops, recipes and spawn biomes are not written by hand: the mod reads them from the game data.

## Editing interactions

Things you get by clicking (shears on a pumpkin, a bucket on a cow) are hardcoded in Minecraft, so the mod can't read them from recipes or loot tables. They are written in `quests/interactions.toml`; after a change, run `python3 tools/convert_interactions.py` and commit the regenerated file. Axe, hoe and shovel interactions are read from the game's `block_transformer` data and need no entry. `/storyquest selftest` fails if a quest asks for an item that nothing explains how to get.

## Building from source

Every push to GitHub builds the jar (Actions tab, artifact `storyquest`). Locally: `./gradlew build`, output in `build/libs/`.

Requires Java 25.

## License

[GNU General Public License v3.0](LICENSE). You may use, change and share StoryQuest, but any distributed version, including a modified one, must be released under the GPL-3.0 with its source code.
