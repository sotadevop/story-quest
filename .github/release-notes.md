StoryQuest 1.4.0 for Minecraft 26.3 (Fabric). Includes everything planned for 1.3.0, which was never released on its own.

## Questlines
- New groups: Beginnings, Life, Adventure, Crafting, Underground, Ocean, Nether, The End
- Quests only wait for another quest when they really need it (its item or place). Quests that don't depend on each other are open at the same time; whole questlines still unlock step by step
- Farming is split into **Animals** and **Plants**; Automation is part of **Farms**, now with 17 farms (cow farm, chicken cooker, villager crop farm, iron farm, automatic sugar cane, kelp, melon and pumpkin farms, mob farm, gold farm, raid farm, guardian farm, enderman farm, AFK fishing...)
- New questlines from 1.3.0: Home and Decoration, Smithing and Trims, Wind and Mace, The Sniffer, Brewing; The Wither is its own line
- Monster Hunter starts with combat lessons (attack timing, critical hits, shield blocking, sword sweep vs axe, full bow draw, Sharpness vs Smite) and now has every common monster as a main quest (new: husk, drowned, stray, bogged, cave spider, slime, phantom, pillager)
- New places: igloo, witch hut, trail ruins, ruined portal, mineshaft, dungeon, fossil, ocean ruins, coral reef; wolf armor in Animals
- Fixed: observers, comparators, daylight detectors and copper bulbs need the Nether, and their quests now wait for it
- Places you visited before a quest opened count right away

## Journal
- **Map view**: switch between List and Map at the top of the Quests tab. The map is laid out from the quests' requirements, can be dragged, and fades quests that don't match the search
- The list shows follow-up quests indented under the quest they build on
- The quest details always come in the same order, with the warning last
- **Guide** tab: how the game works since 1.9 (fighting, sprinting, swimming, hunger, villagers, enchanting levels and more)
- **Style** setting: Modern (rounded, default) or Vanilla (square) for the journal, Discoveries and the tracker

## Discoveries
- Entries you haven't found yet show their name, "Not found yet", and everything that gets you there (where to look, recipes, loot, drops, biomes); search finds them too
- New categories: **Enchantments** (levels, items, what it can't be combined with, where it comes from) and **Effects** (what it does, potions and their durations)
- Weapons show damage per hit, attacks per second, damage per second and durability
- Optional **Locator** ("Locate nearest" for structures and biomes), off by default. Server owners can turn it off for everyone in config/storyquest-server.json
- Big mobs (ghasts, the dragon) count as seen from further away, and a mob that hurts you counts as seen
- **Ways to get it**: items you get by clicking something now say so, for example right-clicking a placed pumpkin with shears for a carved pumpkin, milking a cow, catching an axolotl with a water bucket, or stripping a log with an axe. Tools, blocks and mobs list what you can do with them under "What you can do with it"

## Quests and tracker
- Quests that ask for several items list each one with a check mark, and the tracker names the first item you're still missing
- With the locator on, "find this place" quests show the direction and distance to the nearest one on the tracker, updated as you walk
- Items in a backpack from another mod count for quests (Sota Tweaks backpack and extra slots; other mods can add theirs with the `storyquest:inventory` entrypoint)
- Journal colors: Auto (default) follows your resource pack, so a dark GUI pack turns the journal dark; Light and Dark still available

## Changed
- The Iron Golem and Copper Golem quests explain how to carve a pumpkin
- Discoveries tabs are in a new order: Items, Biomes, Structures, Underground, Mobs, Enchantments, Effects. The tab opens on Items
- After you finish a quest, the tracker continues with the same questline
- The tracker and journal say "Not in your inventory" for tools a quest needs

## Requirements
- Minecraft 26.3, Fabric Loader 0.19.5 or newer, Fabric API
- Optional: Mod Menu, for the settings screen
- Multiplayer: the server and every player need the mod
- Progress from earlier versions is kept
