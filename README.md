# StoryQuest

Fabric mod for Minecraft 26.3: a guided quest system with main and side quests, a quest journal and an on-screen tracker. Successor of the "Minecraft Quest" data pack. Personal project.

## Requirements

- Minecraft: Java Edition 26.3
- Fabric Loader 0.19.5 or newer and Fabric API

## Install

1. Download the jar from the [latest release](../../releases/latest).
2. Put it into the `mods` folder together with [Fabric API](https://modrinth.com/mod/fabric-api).

In multiplayer, both the server and every client need it.

## Playing

- The tracker on the right shows your next main quest (and a recommended side quest, if there is one).
- `J` opens the quest journal (change it under Options > Controls > Key Binds). Select a quest and press Track to pin it to the tracker; press again to unpin.
- Settings: Options > "StoryQuest..." (or Mods > StoryQuest > Configure with Mod Menu): show or hide the tracker, rounded or square tracker corners, journal dark mode. Saved in `config/storyquest.json`.
- The journal's Discoveries tab collects structures, biomes, underground features, mobs and items you have found, with a written guide for each and facts (loot sorted by chance, drops, recipes, spawn biomes, where blocks generate) read from the game data.
- The Quests tab has a search box that finds quests in every questline.
- `/storyquest progress` lists your progress in chat. With cheats on, `/storyquest reset quests|discoveries|all`, `/storyquest unlockall` and `/storyquest complete <quest>` help with testing.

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
