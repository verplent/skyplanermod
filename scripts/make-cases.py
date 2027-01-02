#!/usr/bin/env python3
"""Makes src/main/resources/planner-data/cases.json: what can be in the chests of the Catacombs and of Kuudra, for the
case openings. Reads the pages of the Hypixel SkyBlock Wiki that were saved as JSON of its api.php (action=parse,
prop=wikitext) in the given folder: kuudra.json (Kuudra/Loot), and I-Loot.json, I-Master_Mode_Loot.json and so on."""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
DATA = ROOT / "src/main/resources/planner-data"
pages = pathlib.Path(sys.argv[1])
names = {entry["n"] for entry in json.loads((DATA / "library.json").read_text("utf-8"))["items"]}
ROMAN = ["", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"]
missing = set()


def text(page):
    return json.loads((pages / page).read_text("utf-8"))["parse"]["wikitext"]["*"]


def name(raw):
    """The name in the library, or None."""
    raw = re.sub(r"^[\d,]+x? ", "", raw.replace("'''", "").strip())
    book = re.fullmatch(r"Enchanted Book (?:&(.+)&|\((.+)\))", raw)
    if book:
        enchant = re.sub(r" (\d+)$", lambda level: " " + ROMAN[int(level[1])], (book[1] or book[2]).strip())
        for tried in (enchant, enchant + " I", "Ultimate " + enchant, "Ultimate " + enchant + " I"):
            if f"Enchanted Book ({tried})" in names:
                return f"Enchanted Book ({tried})"
    for tried in (raw, raw + " Pet", re.sub(r" \((.+)\)$", "", raw)):
        if tried in names:
            return tried
    missing.add(raw)
    return None


def add(table, raw, weight):
    found = name(raw)
    if found and weight > 0:
        table[found] = round(max(table.get(found, 0), weight), 5)


dungeon = {}
for floor in ROMAN[1:8]:
    for master, page in (("F", "Loot"), ("M", "Master_Mode_Loot")):
        chests = dungeon.setdefault(master + str(ROMAN.index(floor)), {})
        for entry in re.findall(r"\{\{Catacombs Chest Loot Table Entry(.*?)\n\}\}", text(f"{floor}-{page}.json"), re.S):
            fields = dict(re.findall(r"\|(\w+) = (.*)", entry))
            weight = float(fields.get("weight", "0").replace(",", "") or 0)
            if "Essence" not in fields["entry"]:
                add(chests.setdefault(fields["chest"].strip(), {}), fields["entry"], weight)

kuudra = {}
for row in text("../kuudra.json").split("|-\n"):
    item = re.search(r"\{\{Slot\|([^}|]+)", row)
    weight = re.search(r"\{\{aqua\|([\d.,]+)", row, re.I)
    if item and weight:
        add(kuudra, item[1], float(weight[1].replace(",", "")))

print("Not in the library:", sorted(missing), file=sys.stderr)
(DATA / "cases.json").write_text(json.dumps({"dungeon": dungeon, "kuudra": kuudra}, separators=(",", ":"), ensure_ascii=False) + "\n", "utf-8")
