# Ziggfreed's CommonLib

The shared library behind Ziggfreed's Hytale mods. It runs their menus, quests, shops, titles and seasonal events, so install it whenever one of them asks for it. It also opens the Temple Hub off the Forgotten Temple and gives server owners one menu for every owner screen.

[MMO Skill Tree](https://www.curseforge.com/hytale/mods/mmo-skill-tree), [RPG Stations](https://www.curseforge.com/hytale/mods/rpg-stations), [Ziggfreed's Mob Scaling](https://www.curseforge.com/hytale/mods/mmo-mob-scaling), [Seasons of Orbis](https://www.curseforge.com/hytale/mods/seasons-of-orbis), [Kweebec Nightmare](https://www.curseforge.com/hytale/mods/kweebec-nightmares) and the MMO Skill Tree content packs all need it. Parties, Records, the quest book, the Claims tab and the owner menu work with CommonLib alone, but most of what you see comes from the mods and packs built on it.

[![Discord](https://img.shields.io/badge/Discord-Join%20Server-5865F2?style=for-the-badge&logo=discord&logoColor=white)](https://discord.gg/5NFdZsUxHZ) [![Ko-fi](https://img.shields.io/badge/Ko--fi-Support-FF5E5B?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/ziggfreed)

---

## What you see in game

- The Temple Hub. On a server with CommonLib alone, talk to the Doorkeeper near the Forgotten Temple's landing and you step into the Concourse, an open temple court with the hub map and the Porter just ahead. With MMO Skill Tree installed, a Razorleaf Runner stands near the landing in his place and takes you in. A pad in the marble alcove takes you back to the temple, and one in the goblins' iron alcove takes you out to the overworld. Goblin builders are at work on the lots around it, where the mods you run open halls of their own. A bell tower, a beacon, a great gate and a windmill stand at the ends of the avenues.
- The Objective Book, your menu for quests, achievements, the Almanac, Records, reputation and Claims. Craft it by hand from leather and plant fiber, or type `/ziggui`.
- A Claims tab where the rewards you earn wait until you take them, so a full bag never costs you one, and nothing on it runs out. A boss you beat leaves a chest where it fell with your share in it, a mod or pack can have a rare kill or a rare block drop one too, and whatever you leave in a chest waits on the tab. Every card in a chest says where its reward came from, and a rolled reward shows how rare it was. Claim something and a notice lists everything you got.
- Dungeons, when a mod or pack adds one, such as the Horseman's Graveyard in [Seasons of Orbis](https://www.curseforge.com/hytale/mods/seasons-of-orbis). Go in through a block, a character or a line in a conversation, and your party gets an area of its own. Clear it and a results screen shows your time and your party's deaths, with a reward to claim. Die in one and you keep your items, though your gear still loses some durability.
- Parties. Type `/zigparty` to start one and invite up to four players who are online.
- Records ranks every player by numbers like Mobs Defeated, Blocks Broken and Playtime, for this week, this month, each season and all time. On the Bosses tab, pick a boss to see its wins and fastest times, and who beat it first. The Dungeons tab ranks the runs you start, clear and fail, and each dungeon's fastest clear. The game's own Deepworks counts too.
- Your Stats, a menu tab that shows what each of your stats is now and everything that gives it to you.
- Titles. Earn them from quests and achievements, then pick one in Settings, under Title, to show beside your name.
- Reputation with characters and factions, from Hated to Exalted. A bar fills as you earn it, and a notice marks each new rank. Gear can make you earn it faster.
- The shop, bounty board and conversation screens that open when you press F on a trader, a board or a character. A bounty board opens on the same quest page as the characters who give out work, with its wallets and a countdown to new contracts.
- Gifts. Point a mod's gift item, such as a Christmas Present from Seasons of Orbis, at a friend to give it to them. It works with PvP off and in the Forgotten Temple.
- Quest lists that show what kind each quest is, with the main quests first, and quest items that drop only for you while you're on that step. Finishing a quest and collecting it each show one notice.
- Your boosts on the buff bar, each with a ring that runs down. A Boost Token starts the boost it carries when you hold right-click. A gear set's bonus shows on the bar too while you wear it.
- A "Lucky find!" note for every bonus drop from any mod, and gear with Combat Luck that makes monsters leave bonus drops more often.
- Damage resistance for gear from the mods and packs that use it: Fire Resistance, Ice Resistance and the rest each cut the damage you take of their type, up to 80%.
- An Almanac page for each seasonal event, with your keepsakes and tallies.
- An achievement its mod retires becomes a Feat of Strength. You keep it and can still collect it.
- A Settings tab to hide or move the quest tracker, pick how many notices you see, and turn off the critical hit word or the lucky find note. `/zighud hide` hides them all at once.
- Every screen in nine languages: English, German, Spanish, French, Hungarian, Italian, Brazilian Portuguese, Russian and Turkish. Menus take the look of the game's own Chapter screen, a wide band over a blurred world with gold titles, and a conversation opens in a panel on the left of the screen.

## Install

Drop the CommonLib jar into your server's `Mods/` folder, next to the mod that needs it. If a mod asks for a minimum version, use that one or newer. Hytale loads CommonLib first, so there is no load order to manage.

Adding it to a singleplayer world you already have? Switch it on in that world's Mods tab, together with the mod that needs it. Hytale leaves a newly added mod off in an existing world, while a dedicated server turns it on by itself.

This version needs a Hytale Update 8 (0.8.x) server and won't load on Update 7. The mods you run on it need their versions for CommonLib 3: MMO Skill Tree 2.0 needs CommonLib 3.0.0, and MMO Skill Tree 1.8.0 stays on CommonLib 2.5.4.

## For server owners

- **`/zigadmin` opens one menu for every owner screen**, on a server running CommonLib alone too: boosts, world rules, level curves, quest settings, NPC placements, the HUD layout and more, each setting with a line of help. An operator opens it; grant `ziggfreed.ziggfreedcommon.command.zigadmin` to let someone else in. Press Help at the top to read what each screen does. A mod that keeps its own admin command, like MMO Skill Tree's `/mmoadmin`, opens the same menu with its own screens first.
- The Kill Drops screen lists every extra drop or command from a kill, from every mod and from your own `mods/ziggfreedcommon/bonus-rows.json`. Switch a row off, or change its mobs and its chance.
- Make content in game. Admins get an Authoring Tools tab in the creative library. Click a character, creature, block or item with the Quest Tool and the quest editor opens with it filled in; the Achievement Editor and the Reputation Editor work the same way, and the Inspect Tool tells you what anything is called. Everything you make is live at once and lands in one server content pack in your mods folder, which `/zigpack export` zips for another server.
- CommonLib's settings live in `mods/ziggfreedcommon/`. Switch a seasonal event off in `calendar.json`, show titles in chat with `"$Chat": true` in `titles.json`, turn Records off with `"$Enabled": false` in `stats.json`, switch a dungeon off or let more players in with `dungeons.json`, or change what a reward chest holds and how long it stays with `reward-chests.json`.
- Switch the way into the Temple Hub off with `{ "Zc_Hub_Doorkeeper": { "Enabled": false } }` in `mods/ziggfreedcommon/npc-placements.json` (with MMO Skill Tree, switch `Mmo_Hall_Runner` off too), and move or switch off the hub's districts in `hub-districts.json`.
- A content pack too old for the mods it was made for is left out at startup, with one warning in the log and one chat line to operators.
- The admin commands, such as `/zigprogress`, `/zigcommerce`, `/zignpc`, `/zigcalendar`, `/zigdungeon` and `/zigclaims`, need a permission nobody holds until you grant it.
- Going back to an older CommonLib? It reads every file and save this one writes, though a player setting that only 3.0 has goes back to its default.

## For mod authors

CommonLib depends on the Hytale server and nothing else. Add it as a `compileOnly` dependency and list `Ziggfreed:ZiggfreedCommon` in your manifest's dependencies so it loads first. Quests, achievements, conversations, shops, boards, placed characters, calendar events, reputations, gear sets, loot, reward chests, boss fights and dungeons are plain JSON in your asset pack, with no Java needed, and the Asset Editor knows every one of them.

It also gives you tracks, a level on its own curve with picks up to whole talent trees and resets; boosts on those tracks under one cap; trainers who teach a track's picks; crowd control any mod can call, which Kweebec Nightmare's Moonbloom uses; and an owner screen for your own settings from one data file. PvP pieces for a PvP pack to build on, a ledger that credits kills and assists and the PvP Rules screen, are in too. Start with the [CommonLib docs](https://mmo-skill-tree-docs.ziggfreed.com/docs/ziggfreedcommon/).

---

Patch notes for every version are on [GitHub](https://github.com/arfemia/ziggfreed-common/tree/main/patch-notes).

Made by Ziggfreed, by [Wintergreen Solutions LLC](https://wintergreen-solutions.com).
