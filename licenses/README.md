# Third-party content

The MIT license in `LICENSE` covers the mod's own code. It does not cover the data in `src/main/resources/planner-data` and the files in `src/client/resources/assets/skyblock-planner`:

- Recipes and item metadata: https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO , MIT (see NEU-LICENSE.txt), and the Hypixel API, https://api.hypixel.net/v2/resources/skyblock/
- Item icons (`textures/icons.png`): the desktop planner's icons, from the Hypixel SkyBlock Wiki, https://hypixelskyblock.minecraft.wiki/ , skins on https://textures.minecraft.net/ and Minecraft's own textures. They belong to their respective owners.
- Large items of the case openings (`textures/case-icons.png`): from the same wiki, put together by `scripts/make-case-icons.py`. They belong to their respective owners.
- Heads of Aura, Nancy and Technoblade (`textures/heads.png`): from the same wiki. They belong to their respective owners.
- Letters (`textures/font`): made from [Noto Sans](https://notofonts.github.io/) by The Noto Project Authors, and its symbols from Noto Sans Math and Noto Sans Symbols 2 by Google, all SIL Open Font License 1.1 (see NOTO-LICENSE.txt).
- The networth (`Networth.java` and `planner-data/networth.json`): ported from [skyhelper-networth](https://github.com/Altpapier/SkyHelper-Networth) 2.13.0, Copyright (c) 2022 Altpapier, MIT (see `planner-data/networth-license.txt`). Prices come from https://github.com/SkyHelperBot/Prices while the game runs.
- The item library (`planner-data/library.json`): the desktop planner's library, from the same sources as its recipes and icons.
- The dye planner (`planner-data/dyes.json`, `dye-armor.png` and `dye-heads.png`): armor pieces, leather colors and heads from the Hypixel API and https://textures.minecraft.net/ ; helmet skins from the items in Hypixel's auction house and the wiki's pages of the skins, whose pictures nine of the heads are rebuilt from; dye colors from https://hypixelskyblock.minecraft.wiki/w/Dyes and the pages of the dyes, armor sets from Module:Armor/Sets of the same wiki, CC BY-SA 4.0; armor, block and player textures from Minecraft, which belong to Mojang.
- The loot of dungeon chests and Kuudra (`planner-data/cases.json`): from the pages of the floors and of Kuudra in the Hypixel SkyBlock Wiki, https://hypixelskyblock.minecraft.wiki/ , CC BY-SA 4.0, turned into weights by `scripts/make-cases.py`.
