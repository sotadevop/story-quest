StoryQuest 1.4.0 for Minecraft 26.3 (Fabric). Includes everything planned for 1.3.0, which was never released on its own.

## Story start
- New worlds in Survival, Hardcore and Adventure start with a short intro: a black screen with dots, then a slow fade-in at the normal spawn. Nothing is placed in the world. Afterwards a chat line says which key opens the journal. Turn it off with `storyIntro` in config/storyquest-server.json
- The journal uncovers itself step by step: at first only **Getting Started** is shown. After Survive the First Night the other questlines and the Discoveries and Guide tabs appear, each tab with a short one-time explanation
- The next quest of a chain shows as "???", quests further down stay hidden and can't be searched, and line counters show "3 / ?" until the line is done. The setting **Show All Quests (spoilers)** shows everything
- The first two lines are now called **Getting Started** and **The Iron Age** (progress is kept)
- Nothing is tracked at the start. The first time you open the journal, the Track button points itself out; the tracker shows only quests you track
- Discoveries don't pop up during the intro or before the first night; what you find is still saved

## Kingdom tab (with KingdomQuest)
- When KingdomQuest is installed too, the journal gets a **Kingdom** tab with four questlines: Rise of a Kingdom (charter, founding, hamlet to citadel), Walls and Guards, Life in the Kingdom and The Wider Realm (25 quests). Without KingdomQuest nothing changes
- Questline files can name a mod they need (`requires_mod`); such lines are only loaded when that mod is installed

## Questlines
- New groups: Beginnings, Life, Adventure, Crafting, Underground, Ocean, Nether, The End
- Quests only wait for another quest when they really need it (its item or place). Quests that don't depend on each other are open at the same time; whole questlines still unlock step by step
- Farming is split into **Animals** and **Plants**; Automation is part of **Farms**, now with 17 farms (cow farm, chicken cooker, villager crop farm, iron farm, automatic sugar cane, kelp, melon and pumpkin farms, mob farm, gold farm, raid farm, guardian farm, enderman farm, AFK fishing...)
- New questlines from 1.3.0: Home and Decoration, Smithing and Trims, Wind and Mace, The Sniffer, Brewing; The Wither is its own line
- Monster Hunter starts with combat lessons (attack timing, critical hits, shield blocking, sword sweep vs axe, full bow draw, Sharpness vs Smite) and now has every common monster as a main quest (new: husk, drowned, stray, bogged, cave spider, slime, phantom, pillager)
- New places: igloo, witch hut, trail ruins, ruined portal, mineshaft, dungeon, fossil, ocean ruins, coral reef; wolf armor in Animals
- Fixed: observers, comparators, daylight detectors and copper bulbs need the Nether, and their quests now wait for it
- Places you visited before a quest opened count right away
- Home and Decoration: hanging signs, chiseled bookshelf, glow item frame, copper lantern and scaffolding, for blocks a returning player wouldn't know about
- New **Horse Armor** quest in Mounts: which horse armor can be crafted (only leather) and where the others are found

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
- **Search by what it does**: type "light sources", "food", "fuel", "compost", "brewing", "weapons", "armor", "blast", "flammable" or "spawn proof" to list every matching item, best first. Light sources show their light level
- Items without a recipe say "Can't be crafted. Only from the sources below."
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

## Creative
- Quests don't count in Creative or Spectator, like Discoveries: flying around or taking items from the creative menu completes nothing. Blocks mined, items crafted and mobs killed there are not counted later either, and combat lessons pause. Items you still carry when you switch back do count. `/storyquest complete` still works

## Commands (cheats or operator)
- `/storyquest reset quests`, `/storyquest reset discoveries`, `/storyquest reset all` reset your progress (the old `/storyquest reset` is replaced by these)
- `/storyquest unlockall` completes every quest and unlocks every discovery at once, without rewards or popups

## Requirements
- Minecraft 26.3, Fabric Loader 0.19.5 or newer, Fabric API
- Optional: Mod Menu, a second way to open the settings (they also open from Options, "StoryQuest...")
- Multiplayer: the server and every player need the mod
- Progress from earlier versions is kept
