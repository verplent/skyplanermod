# SkyBlock Planner Mod

The whole [SkyBlock Planner](https://github.com/verplent/skyblock-planner) inside Minecraft, as a [Fabric](https://fabricmc.net) mod for Minecraft 26.3. The same file runs on Windows and Linux.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) for Minecraft 26.3.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) and `skyblock-planner-mod-….jar` from the releases of this repository into the `mods` folder: `%APPDATA%\.minecraft\mods` on Windows, `~/.minecraft/mods` on Linux.

On the first start, the mod downloads the browser that shows the planner (Chromium, through [MCEF Modern](https://modrinth.com/mod/mcef-modern), which is part of the mod). It is ready a bit later, and the planner shows how far it is.

## Use

- **Right shift**, `/sp` or `/skyplanner` opens the planner. `/sp hyperion` searches for that right away. The key can be changed in the game's controls. If another mod opens its menu with the same key, the planner opens instead of it.
- **Escape** closes the planner. It stays on the page where you were.
- **Ctrl and +, − or the mouse wheel** change the size, and **Ctrl and 0** goes back to the normal one.
- **Pinned recipes** are also shown at the top left while you play, with the raw materials that are still missing. Only the items in your inventory count there.
- **The timer and the pop-ups for events** are shown over the game. Drag the timer by its dots while the planner is open.
- **The Glass theme** lets you see the game through the planner. You can then also move it by its top bar and make it as large as the window.

These are the pages of the desktop app, so everything in it is also here. Its updates arrive through the same update button, without a new version of the mod.

Your progress is separate from the desktop app's. To take it along, use Export in the settings of the app and Import in those of the mod. The browser keeps it in `config/mcef-modern/cache`, everything else is in `config/skyblock-planner`.

## Change the mod

| Folder | What's in it |
| --- | --- |
| `src/client` | What the desktop app does for its pages, in the game: `PlannerApp` runs them, `PageServer` hands them out, `PageView` draws them, `PageEvents` has links, questions and files |
| `src/client/resources/planner-bridge.js` | The first script of every page, which connects it to the mod |
| `src/main` | The updates, the API key and the materials of the pinned recipes, without any Minecraft code |
| `src/main/resources/planner-data` | The recipes for the pinned recipes, as JSON |
| `src/test` | Tests of `src/main` |
| `src/gametest` | Starts the real game, uses the planner and takes screenshots |

The planner's pages come from a release of the desktop planner. To ship newer ones, change `planner_version`, `planner_native` and `planner_sha512` in `gradle.properties` to what the `update.json` of that release says. When `planner_native` changes, the pages expect something new from the app around them, so look at what changed in `src-tauri` first.

You need Java 25. On Windows, write `gradlew` instead of `./gradlew`:

```
./gradlew build
./gradlew runClient
./gradlew runClientGameTest
```

The recipes for the pins come from the desktop planner. After it changed there, run this with [Node.js](https://nodejs.org) and commit the result:

```
node scripts/export-data.js ../skyblock-planner
```

New items also need their icons. `scripts/make-assets.py` says how to make them. The icons are in the order of the items, so always run it after the data changed.

Every change is built and tested on Windows and Linux. What reaches `main` is published as a new release, and the last part of the version number goes up by itself. Change the first two parts in `gradle.properties`.

## License

The code is under the [MIT license](LICENSE). The game data belongs to others and keeps its own licenses, listed in [licenses](licenses/README.md). This is an independent fan project, not affiliated with Hypixel or Mojang.
