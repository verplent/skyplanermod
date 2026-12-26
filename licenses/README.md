# Third-party content

The MIT license in `LICENSE` covers the mod's own code. It does not cover the data in `src/main/resources/planner-data`, the files in `src/client/resources/assets/skyblock-planner` and what the build adds to the jar:

- The planner's pages (`planner.pages`), a release of https://github.com/verplent/skyblock-planner . Its "Data & credits" page and its repository list the sources and licenses of what is in them.
- The embedded browser (`META-INF/jars/mcef-modern-*.jar`), unchanged: MCEF Modern by DimasKama, LGPL 2.1, https://github.com/DimasKama/mcef-modern . Its license is inside of that jar. You can replace it with another version by putting that into the `mods` folder. It contains jcefmaven (Apache 2.0) and JCEF (BSD), and downloads Chromium (BSD, https://www.chromium.org/) from https://github.com/jcefmaven/jcefmaven/releases on the first start.
- Recipes and item metadata: https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO , MIT (see NEU-LICENSE.txt), and the Hypixel API, https://api.hypixel.net/v2/resources/skyblock/
- Item icons (`textures/icons.png`): the desktop planner's icons, from the Hypixel SkyBlock Wiki, https://hypixelskyblock.minecraft.wiki/ , skins on https://textures.minecraft.net/ and Minecraft's own textures. They belong to their respective owners.
- Letters (`textures/font`): made from [Inter](https://rsms.me/inter/) by The Inter Project Authors, SIL Open Font License 1.1 (see INTER-LICENSE.txt).
