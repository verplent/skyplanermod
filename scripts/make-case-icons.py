"""Makes textures/case-icons.png and planner-data/case-icons.json: the items of the case openings in 192 x 192 pixels.

icons.png has them in 32 x 32, which is blurry when a case shows them large. The pictures come from the Hypixel SkyBlock
Wiki: the game's own pixels ten times as large, and heads in 300 x 300.

    SKYBLOCK_PLANNER_CASE_ITEMS=items.tsv ./gradlew :26.3:test --tests '*CaseLootTest*'
    python3 scripts/make-case-icons.py items.tsv folder-for-the-downloads
"""
import json
import pathlib
import subprocess
import sys
import urllib.parse

from PIL import Image

API = "https://hypixelskyblock.minecraft.wiki/api.php?"
ROOT = pathlib.Path(__file__).resolve().parent.parent
CELL, COLUMNS, SMALL, SMALL_COLUMNS = 192, 14, 32, 60
# The wiki's page shows something else, or there is no page.
KEEP = ("Dusty Travel Scroll", "Enchanted Book (")


def ask(**query):
    query.update(format="json", formatversion=2, redirects=1, action="query")
    answer = subprocess.run(["curl", "-sSf", "--max-time", "30", API + urllib.parse.urlencode(query)], capture_output=True, check=True).stdout
    return json.loads(answer)["query"]


def find(titles, picture, **query):
    """The address of a picture for each of the titles that has one."""
    found = {}
    for start in range(0, len(titles), 50):
        part = titles[start:start + 50]
        answer = ask(titles="|".join(part), **query)
        moved = {one["from"]: one["to"] for key in ("normalized", "redirects") for one in answer.get(key, [])}
        pages = {page["title"]: page for page in answer["pages"]}
        for title in part:
            at = title
            while at in moved:
                at = moved[at]
            address = picture(pages.get(at, {}))
            if address:
                found[title] = address
    return found


items = {}
for line in pathlib.Path(sys.argv[1]).read_text("utf-8").splitlines():
    icon, name = line.split("\t")
    items[name] = int(icon)
folder = pathlib.Path(sys.argv[2])
folder.mkdir(parents=True, exist_ok=True)

names = [name for name in items if not name.startswith(KEEP)]
# A file with the item's name is the item. The picture of a page can also be a whole set of armor.
files = find(["File:" + name + ".png" for name in names], lambda page: (page.get("imageinfo") or [{}])[0].get("url"), prop="imageinfo", iiprop="url")
pages = find(names, lambda page: page.get("original", {}).get("source"), prop="pageimages", piprop="original", pilimit=50)
source = {}
for name in names:
    address = files.get("File:" + name + ".png") or pages.get(name)
    if address:
        source.setdefault(items[name], address)
    else:
        print("No picture of", name)
config = "".join(f'url = "{address}"\noutput = "{folder / str(icon)}"\n' for icon, address in source.items() if not (folder / str(icon)).exists())
if config:
    subprocess.run(["curl", "-sSf", "--parallel", "--parallel-max", "4", "-K", "-"], input=config.encode(), check=True)

small = Image.open(ROOT / "src/client/resources/assets/skyblock-planner/textures/icons.png").convert("RGBA")
icons = sorted(set(items.values()))
sheet = Image.new("RGBA", (COLUMNS * CELL, -(-len(icons) // COLUMNS) * CELL))
for index, icon in enumerate(icons):
    if icon in source:
        picture = Image.open(folder / str(icon)).convert("RGBA")
    else:
        x, y = icon % SMALL_COLUMNS * SMALL, icon // SMALL_COLUMNS * SMALL
        picture = small.crop((x, y, x + SMALL, y + SMALL))
    pixels = picture.resize((16, 16), Image.NEAREST)
    if picture.width == picture.height and pixels.resize(picture.size, Image.NEAREST).tobytes() == picture.tobytes():
        cell = pixels.resize((CELL, CELL), Image.NEAREST)
    else:
        if picture.width > 160:
            picture = picture.crop(picture.getbbox())
        scale = (184 if picture.width > 160 else CELL) / max(picture.size)
        size = (round(picture.width * scale), round(picture.height * scale))
        picture = picture.convert("RGBa").resize(size, Image.LANCZOS if picture.width > SMALL else Image.NEAREST).convert("RGBA")
        cell = Image.new("RGBA", (CELL, CELL))
        cell.paste(picture, ((CELL - size[0]) // 2, (CELL - size[1]) // 2))
    sheet.paste(cell, (index % COLUMNS * CELL, index // COLUMNS * CELL))
sheet.save(ROOT / "src/client/resources/assets/skyblock-planner/textures/case-icons.png", optimize=True)
(ROOT / "src/main/resources/planner-data/case-icons.json").write_text(json.dumps(icons, separators=(",", ":")) + "\n", "utf-8")
print(len(icons), "icons,", len(source), "from the wiki")
