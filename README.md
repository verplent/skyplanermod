# SkyBlock Planner Mod

The recipes and pins of the [SkyBlock Planner](https://github.com/verplent/skyblock-planner) inside Minecraft, drawn by the game itself, as a [Fabric](https://fabricmc.net) mod for Minecraft 26.2 and 26.3. The same files run on Windows and Linux.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) for Minecraft 26.2 or 26.3.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) for your Minecraft version and `skyblock-planner-loader-….jar` from the [latest release](https://github.com/verplent/skyplanermod/releases/latest) into the `mods` folder: `%APPDATA%\.minecraft\mods` on Windows, `~/.minecraft/mods` on Linux.

The loader is the same small file for every Minecraft version. You only do this once. Like the loader of Stray, it has no mod inside: every time the game starts, it asks GitHub for the latest release, downloads the mod for your Minecraft version from it and loads it right away. So the first start needs internet. With **Update to Actions builds instead of releases** in the planner's settings, it also takes builds of open pull requests, which can contain unfinished work. Without internet it uses the last version it has. If the game does not get to the menu with a new version, the next start uses the one before.

If you put the loader into the folder before 30 December 2026 and the planner stopped updating, download the loader again. Old loaders that got version 0.3.54 are replaced by themselves: that mod downloads the new loader and puts it in place of the old one when the game closes.

`skyblock-planner-mod-<your Minecraft version>-….jar` is the mod without the loader, for those who want to stay on one version. Only put one of the two into the folder.

The planner is made of the game's own screens, without a browser, so it opens at once and needs nothing extra to download.

## Use

- **Right shift**, `/sp` or `/skyplanner` opens the planner. `/sp hyperion` searches for that right away. The key can be changed in the planner's settings, and also removed in the game's controls. If another mod opens its menu with the same key or takes it away, it still opens the planner.
- **Your pins are the same in the desktop planner**, if that is installed. Changes go both ways while both are open, and nothing is lost if one was closed.
- **It opens on the Overview**, with your skills, pins, tasks and the mayor.
- **The item library** has every item of SkyBlock. **Just type** to search, and **Enter** opens the first result.
- **An item's page** shows its crafting or forge recipe and everything it takes, down to the raw materials, counting what you carry. Click an ingredient to open its page, and **Back** or the back button of the mouse goes back.
- **Open in Bazaar** or **Open in Auction House** on an item's page closes the planner and searches for the item there. Hypixel only allows that with an active Booster Cookie. What players can't sell has no such button.
- **Pin** an item to keep its missing materials on the Pinned page and over the game.
- **The Player inspector** shows any player's skills, Slayers, dungeons, HOTM, collections and more, their networth by category, every item in their inventory, ender chest, backpacks, wardrobe and bags with its lore and value, and their pets. What is in their Forge, with the time left, is on the first tab. It uses the same player service as the Stray mod, so it needs no API key. The networth counts like the desktop planner's, with [skyhelper-networth](https://github.com/Altpapier/SkyHelper-Networth) ported to Java and SkyHelper's prices. Mark players to keep them in the list under the search.
- **The HOTM Calculator** is the desktop planner's: click a perk to unlock the way to it, set its level, and see the powder it takes. It has five loadouts and the recommended builds. **Load … into HOTM Calculator** in the Player inspector puts a player's tree into it.
- **The pages of every skill, the Slayers, the Catacombs and the Rift** are the desktop planner's: a level planner that counts the XP and actions left, the field guide with the wiki's tables, the collections, the floors and classes of the Catacombs, the Rift checklist and the attribute shards. **Data & credits** has every table. What you fill in is kept.
- **The Mining trails** are the desktop planner's: for Mining Speed, Mining Fortune, Pristine, Spread, Wisdom and the other stats, every source as a checklist for the armor and tool you pick, with the share you have; the Essence Shops; Mining Accessories with your Magical Power; Mining Hunting with the shards each attribute needs and its fusions; the Event Calendar with the current mayor's events; and Mining Entities, every mob with its drops.
- **The Nucleus Calculator, Kat pet care and the Museum** are the desktop planner's: the runs a Crystal Nucleus item takes and their chances; what Kat needs to upgrade every pet, with each rarity's stats and effects, which the page of every pet shows too; and every museum donation with its SkyBlock XP, milestones and rewards, ticked off as you donate.
- **The Overview and the Item value tracker** are the desktop planner's: your skills, pinned recipes, a to-do list and the mayor, minister and election; and live Bazaar and Auction House prices of the items you track, with price alerts that pop up in the game.
- **Mining** in the side menu opens and closes: a click shows the calculators, the recipes and the trails.
- **The Recipes menu**, under Mining, is the desktop planner's: drill parts, gear, tools, every mining pet with what Kat takes for each rarity, and the full projects, sorted by their HOTM tier.
- **The Dye Planner** is the desktop planner's: every armor piece of the game on a player you can turn, in its real colors and textures, with every helmet skin and every dye. Wear and dye whole sets, or pick a slot to mix pieces and dye them one by one.
- **The search calculates** like the desktop planner's: type `64 * 1.5k` or `2m / 3`, and **Enter** copies the result.
- **Your player** in the settings is the desktop planner's profile sync: the planner loads your SkyBlock profile every 5 minutes, through the same player service, and then also counts what is in your ender chest, backpacks, vault and sacks, your essence and your pets. Your Forge shows on the Overview. Each sync also fills in your skill, Slayer and dungeon levels, collections, attribute shards and cleared floors on the skill pages, ticks the trails for what you own (gear, accessories, pets at level 100, HOTM perks, collection tiers), and ticks museum donations that the items themselves still mark. Without a saved player it uses the name you play with. **Remove player** turns it off.
- **Notifications** are the desktop planner's: a pop-up before an event of the calendar starts, 0 to 60 minutes ahead, and when an item in your Forge is done. Turn each event on or off, and the sound. Price alerts follow the same switch. Open them from the settings or the Event calendar.
- **The themes** of the desktop planner are in the settings: Ember, Burgundy and Glass. Glass makes the planner see-through, so the game shows behind it, with its opacity and color.
- **Animations**: the planner opens, closes and moves smoothly, and so do the pop-ups, the timer and the pinned items. An item that you collect lights up in the pins. **Animations** in the settings turns all of it off.
- **Escape** closes the planner.
- **Ctrl and +, − or Ctrl and the mouse wheel** change the size, and **Ctrl and 0** goes back to the normal one.
- **Pinned recipes** are also shown at the top left while you play, with the raw materials that are still missing. Only the items in your inventory count there.
- **Case openings**: the loot of Crystal Nucleus runs, Vanguard corpses, Kuudra chests and dungeon chests rolls by like a case before you see what you got. Until it stops, the chat lines and the sounds that would spoil it are held back. Each one has its own switch in the settings, and all of them start turned off. You stand still while it rolls, Escape skips it, and `/sp case nucleus` (or `vanguard`, `kuudra`, `dungeon`) shows one with made-up loot.
- **Overlay settings** in the planner's settings, or `/sp overlays`, shows the pinned items, the timer and the pop-ups over the game. Drag them to where you want them, change the color of their background and how much you see through it, and turn each of them or all of them on or off.
- **The timer** opens from the side menu and stays over the game. Scroll over its hours, minutes or seconds to change them. When it ends, it rings and shows a pop-up. Drag it while the planner is open.
- **Move the planner** by its top bar.

Everything the mod keeps is in `config/skyblock-planner`.

**Updates need no click.** Whenever the game starts, the loader gets the newest mod. To get something new, just restart the game. If a download takes too long, it is there at the start after that.

## Change the mod

| Folder | What's in it |
| --- | --- |
| `src/client` | The planner in the game: `PlannerScreen` has its pages, `PlannerApp` the pins, pop-ups and settings, `Timer` the timer, `PinHud` and `OverlayScreen` what is shown over the game, and `Ui` draws all of it |
| `src/main` | The recipes, the materials of an item, the settings and the file shared with the desktop planner, without any Minecraft code |
| `src/main/resources/planner-data` | The items and recipes, as JSON |
| `loader` | The jar for the `mods` folder: `Builds` finds the newest build in GitHub's JSON of a release and downloads it, `PlannerLoader` adds it to the game |
| `src/test` | Tests of `src/main` |
| `src/gametest` | Starts the real game, uses the planner and takes screenshots |
| `versions` | What differs for each Minecraft version: Minecraft and Fabric API, in `gradle.properties` |

You need Java 25. On Windows, write `gradlew` instead of `./gradlew`. `build` makes the jars for every Minecraft version; the others need the version first:

```
./gradlew build
./gradlew :26.3:runClient
./gradlew :26.3:runClientGameTest
./gradlew :26.3:runLoaderGameTest
```

`/sp debug` shows the version, what the mod costs per frame and how far its animations are. `./gradlew -Pdebug build` makes jars that show it from the start. `SKYBLOCK_PLANNER_ANIMATIONS=1 ./gradlew :26.3:runClientGameTest` only tests the animations.

`SKYBLOCK_PLANNER_FRAMES=1 ./gradlew :26.3:runClientGameTest` measures instead what the overlays and each page of the planner add to a frame (`FrameTimes`). Draw several rectangles or corners as one with `Shapes`, because the game compares every single thing on the screen with all others.

One source tree serves every Minecraft version, through [Stonecutter](https://stonecutter.kikugie.dev). The code in `src` is written for the newest one, 26.3. Where 26.2 needs other code, it is in `//? if >=26.3 {` … `//?} else {` blocks, and the older version's code is a comment. Names that only moved are swapped in `stonecutter.gradle.kts`. `./gradlew "Set active project to 26.2"` turns the comments around, to work on the 26.2 code in the IDE; switch back to 26.3 before committing.

There is one loader for every version. It looks at the version of the game, reads `https://api.github.com/repos/verplent/skyplanermod/releases/latest` (or `releases/tags/actions-build`), and takes `skyblock-planner-mod-<version>-….jar` from it, checked with the SHA-256 that GitHub gives for every file. The loaders from before read `build-….properties` of the release instead, which releases no longer have. They keep the last version they downloaded; from v0.3.54 on, that version replaces them with the new loader (`LoaderSwap`).

The items and recipes come from the desktop planner. After it changed there, run this with [Node.js](https://nodejs.org) and commit the result:

```
node scripts/export-data.js ../skyblock-planner
```

That also takes over the armor, dyes and textures of the dye planner. Then the item library, with every item's details and icon, and the fonts, which have the letters of all its names (Python with Pillow and fontTools):

```
node scripts/read-library.js ../skyblock-planner build
python scripts/make-library.py ../skyblock-planner build
python scripts/make-fonts.py /usr/share/fonts/noto
```

What the Bazaar sells and what nobody can auction comes from Hypixel: `node scripts/make-market.js`.

`runLoaderGameTest` runs the same test with the finished jars: the loader is in the `mods` folder and downloads a newer build from a local release. GitHub uses this one.

Every change is built and tested on Windows and Linux. The newest build, also of a pull request, goes into the `actions-build` pre-release. What reaches `main` is published as a new release, and the last part of the version number goes up by itself. Change the first two parts in `gradle.properties`.

## License

The code is under the [MIT license](LICENSE). The game data belongs to others and keeps its own licenses, listed in [licenses](licenses/README.md). This is an independent fan project, not affiliated with Hypixel or Mojang.
