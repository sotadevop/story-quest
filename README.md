# StoryQuest

Fabric mod for Minecraft 26.3: a guided quest system with main and side quests, a quest journal and an on-screen tracker. Successor of the "Minecraft Quest" data pack. Personal project.

## Install

Put the jar into the `mods` folder together with Fabric API. In multiplayer, both the server and every client need it.

## Build

Every push to GitHub builds the jar (Actions tab, artifact `storyquest`). Locally: `./gradlew build`, output in `build/libs/`.

Requires Java 25.

## Editing quests

Quests are written in `quests/quests.toml`. After a change, run `python3 tools/convert_quests.py` (Python 3.11+) and commit the regenerated files under `src/main/resources/data/`. CI fails if they are out of date. In game, `/reload` picks up changed quest files and `/storyquest info` lists what was loaded.
