# SkyBlock Planner Mod

The whole [SkyBlock Planner](https://github.com/verplent/skyblock-planner) inside Minecraft, as a [Fabric](https://fabricmc.net) mod for Minecraft 26.2 and 26.3. The same files run on Windows and Linux.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) for Minecraft 26.2 or 26.3.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) for your Minecraft version and `skyblock-planner-loader-….jar` from the [latest release](https://github.com/verplent/skyplanermod/releases/latest) into the `mods` folder: `%APPDATA%\.minecraft\mods` on Windows, `~/.minecraft/mods` on Linux.

The loader is the same file for every Minecraft version. You only do this once. Every time the game starts, the loader gets the newest version of the mod that GitHub Actions has built and tested, and loads it right away. With **Update to Actions builds instead of releases** in the planner's settings, it also takes builds of open pull requests, which can contain unfinished work. Without internet it uses the last version it has. If the game does not get to the menu with a new version, the next start uses the one that came with the loader.

`skyblock-planner-mod-<your Minecraft version>-….jar` is the mod without the loader, for those who want to stay on one version. Only put one of the two into the folder.

On the first start, the mod downloads the browser that shows the planner (Chromium, through [MCEF Modern](https://modrinth.com/mod/mcef-modern), which is part of the mod). It is ready a bit later, and the planner shows how far it is.

## Use

- **Right shift**, `/sp` or `/skyplanner` opens the planner. `/sp hyperion` searches for that right away. The key can be changed in the planner's settings, and also removed in the game's controls. If another mod opens its menu with the same key or takes it away, it still opens the planner.
- **Your progress is the same in the desktop planner**, if that is installed. Changes go both ways while both are open, and nothing is lost if one was closed.
- **Just type** to search, or press **Ctrl + F**.
- **Escape** closes the planner. It stays on the page where you were.
- **Ctrl and +, − or the mouse wheel** change the size, and **Ctrl and 0** goes back to the normal one.
- **Pinned recipes** are also shown at the top left while you play, with the raw materials that are still missing. Only the items in your inventory count there.
- **Overlay settings** in the planner's settings, or `/sp overlays`, shows the pinned items, the timer and the pop-ups over the game. Drag them to where you want them, change the color of their background and how much you see through it, and turn each of them or all of them on or off.
- **The timer and the pop-ups for events** are shown over the game. Drag the timer by its dots while the planner is open.
- **The Glass theme** lets you see the game through the planner. You can then also move it by its top bar and make it as large as the window.

These are the pages of the desktop app, so everything in it is also here.

**Updates need no click.** Whenever the game starts, the loader gets the newest mod and the mod gets the newest pages of the planner. To get something new, just restart the game. If a download takes too long, it is there at the start after that. **Updates** in the planner's settings shows the version.

Your progress is separate from the desktop app's. To take it along, use Export in the settings of the app and Import in those of the mod. The browser keeps it in `config/mcef-modern/cache`, everything else is in `config/skyblock-planner`.

## Change the mod

| Folder | What's in it |
| --- | --- |
| `src/client` | What the desktop app does for its pages, in the game: `PlannerApp` runs them, `PageServer` hands them out, `PageView` draws them, `PageEvents` has links, questions and files |
| `src/client/resources/planner-bridge.js` | The first script of every page, which connects it to the mod |
| `src/main` | The updates, the API key and the materials of the pinned recipes, without any Minecraft code |
| `src/main/resources/planner-data` | The recipes for the pinned recipes, as JSON |
| `loader` | The jar for the `mods` folder: `Builds` finds and downloads the newest build, `PlannerLoader` adds it to the game |
| `src/test` | Tests of `src/main` |
| `src/gametest` | Starts the real game, uses the planner and takes screenshots |
| `versions` | What differs for each Minecraft version: Minecraft, Fabric API and the browser, in `gradle.properties` |

The planner's pages come from a release of the desktop planner. To ship newer ones, change `planner_version`, `planner_native` and `planner_sha512` in `gradle.properties` to what the `update.json` of that release says. When the `native` there is higher than `planner_native`, the pages expect something new from the app around them, so look at what changed in `src-tauri` first.

You need Java 25. On Windows, write `gradlew` instead of `./gradlew`. `build` makes the jars for every Minecraft version; the others need the version first:

```
./gradlew build
./gradlew :26.3:runClient
./gradlew :26.3:runClientGameTest
./gradlew :26.3:runLoaderGameTest
./gradlew :26.3:runLoaderGameTest -PbuiltIn
```

One source tree serves every Minecraft version, through [Stonecutter](https://stonecutter.kikugie.dev). The code in `src` is written for the newest one, 26.3. Where 26.2 needs other code, it is in `//? if >=26.3 {` … `//?} else {` blocks, and the older version's code is a comment. Names that only moved are swapped in `stonecutter.gradle.kts`. `./gradlew "Set active project to 26.2"` turns the comments around, to work on the 26.2 code in the IDE; switch back to 26.3 before committing.

There is one loader for every version. It looks at the version of the game and reads `build-<version>.properties` of the release. It also has the mod for every version built in, for the first start without internet; what is the same in all of them is only in there once. `build.properties` is the one for 26.3, for the loaders from before there was one for each version.

The recipes for the pins come from the desktop planner. After it changed there, run this with [Node.js](https://nodejs.org) and commit the result:

```
node scripts/export-data.js ../skyblock-planner
```

New items also need their icons. `scripts/make-assets.py` says how to make them. The icons are in the order of the items, so always run it after the data changed.

`runLoaderGameTest` runs the same test with the finished jars: the loader is in the `mods` folder and downloads a newer build from a local folder. GitHub uses this one. With `-PbuiltIn`, there is no newer build, and the loader uses the one that it comes with.

Every change is built and tested on Windows and Linux. The newest build, also of a pull request, goes into the `actions-build` pre-release. What reaches `main` is published as a new release, and the last part of the version number goes up by itself. Change the first two parts in `gradle.properties`.

## License

The code is under the [MIT license](LICENSE). The game data belongs to others and keeps its own licenses, listed in [licenses](licenses/README.md). This is an independent fan project, not affiliated with Hypixel or Mojang.
