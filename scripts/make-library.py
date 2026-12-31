"""Makes the mod's item library and its icons from what scripts/read-library.js read in the desktop planner.

    pip install pillow
    node scripts/export-data.js ../skyblock-planner
    npm install --no-save playwright
    node scripts/read-library.js ../skyblock-planner build
    python scripts/make-library.py ../skyblock-planner build

It writes planner-data/library.json, hotm.json, players.json and guides.json, adds each item's icon to planner-data/items.json, and draws textures/icons.png
with every icon once.
"""
import base64
import io
import json
import re
import subprocess
import urllib.parse
import sys
from pathlib import Path

from PIL import Image

planner, read = Path(sys.argv[1]), Path(sys.argv[2])
root = Path(__file__).parent.parent
assets = root / 'src/client/resources/assets/skyblock-planner'
data = root / 'src/main/resources/planner-data'
CELL = 32
COLUMNS = 60

library = json.loads((read / 'library.json').read_text('utf-8'))
recipe_icons = json.loads((read / 'recipe-icons.json').read_text('utf-8'))
items_file = json.loads((data / 'items.json').read_text('utf-8'))

sources = []
index = {}


def icon(source):
    """The place of the picture in the sheet, -1 for none."""
    if not source:
        return -1
    if source not in index:
        index[source] = len(sources)
        sources.append(source)
    return index[source]


for name, item in items_file['items'].items():
    item['icon'] = icon(recipe_icons.get(name))


SKIPPED = {'id', 'n', 'icon', 'tier', 'category', 'l', 'hint', 'm', 'routes', 'use', 'offers', 'loot', 'rift'}
SKILLS = {'CATACOMBS': 'Catacombs', 'SLAYER': 'Slayer', 'RIFT': 'The Rift'}


def pretty(value):
    """Like pretty() of the desktop planner's library, only to know whether there is something to show."""
    if value is None:
        return '—'
    if isinstance(value, list):
        return ' · '.join(pretty(v) for v in value)
    if isinstance(value, dict):
        return '  /  '.join(f'{k} → {pretty(v)}' for k, v in value.items())
    return str(value)


def entry(item_id, item):
    """Leaves out what is empty, so that the file stays small. The other fields of the item are folds of its details."""
    found = {'id': item_id, 'n': item['n'], 'icon': icon(item.get('icon'))}
    for key, short in (('tier', 'tier'), ('category', 'cat'), ('l', 'l'), ('hint', 'hint'), ('routes', 'routes'), ('use', 'use'),
                       ('offers', 'offers'), ('loot', 'loot'), ('rift', 'rift')):
        if item.get(key):
            found[short] = item[key]
    folds = []
    for key, value in item.items():
        if key not in SKIPPED and pretty(value):
            title = SKILLS.get(key, key.replace('_', ' '))
            folds.append([title[0].upper() + title[1:], value])
    if folds:
        found['folds'] = folds
    return found


entries = [entry(item['id'], item) for item in library['order']]
others = [entry(item_id, item) for item_id, item in library['extra'].items()]
by_name = {item['n']: item.get('icon') for item in library['order']}


def local(source):
    """A picture of the wiki, like the Nucleus Calculator's Divan's Alloy, is the library's picture of that item."""
    if not source or not source.startswith('http'):
        return source
    name = urllib.parse.unquote(source.split('?')[0].rsplit('/', 1)[-1])
    name = re.sub(r'^\d+px-|_\(v\d+\)|\.png$', '', name).replace('_', ' ')
    return by_name.get(name, source)


nav = {label: icon(local(source)) for label, source in library['nav']}

# The trails of the Mining page, its accessories, attributes and mobs. Their pictures join the sheet, the trails'
# own pictures the side menu's.
trails = json.loads((read / 'trails.json').read_text('utf-8'))
trails.update(json.loads((read / 'trails-extra.json').read_text('utf-8')))
for label, source in json.loads((read / 'trail-icons.json').read_text('utf-8')).items():
    nav.setdefault(label, icon(local(source)))
trails['icons'] = {name: icon(source) for name, source in trails['icons'].items()}
for mob in trails['mobs']:
    mob['icon'] = icon(mob.pop('icon'))
    for key in ('url', 'aliases'):
        mob.pop(key, None)
trails['meta'] = {name: {k: v for k, v in meta.items() if v and k != 'wiki'} for name, meta in trails['meta'].items()}
trails['meta'] = {name: meta for name, meta in trails['meta'].items() if meta}
(data / 'trails.json').write_text(json.dumps(trails, ensure_ascii=False, separators=(',', ':')) + '\n', 'utf-8')

# The Nucleus Calculator's loot table, and the pages of Kat's pet care and the Museum.
nucleus = json.loads((read / 'nucleus.json').read_text('utf-8'))
nucleus['icons'] = {name: icon(source) for name, source in nucleus['icons'].items() if source}
(data / 'nucleus.json').write_text(json.dumps(nucleus, ensure_ascii=False, separators=(',', ':')) + '\n', 'utf-8')
(data / 'dyes.json').write_text(json.dumps(json.loads((read / 'dyes.json').read_text('utf-8')), ensure_ascii=False, separators=(',', ':')) + '\n', 'utf-8')
(data / 'pages.json').write_text(json.dumps(json.loads((read / 'pages.json').read_text('utf-8')), ensure_ascii=False, separators=(',', ':')) + '\n', 'utf-8')
lines = [json.dumps(item, ensure_ascii=False, separators=(',', ':')) for item in entries]
other_lines = [json.dumps(item, ensure_ascii=False, separators=(',', ':')) for item in others]
(data / 'library.json').write_text('{"format":1,\n"logo":' + str(icon(library['logo'])) + ',\n"nav":' + json.dumps(nav, ensure_ascii=False, separators=(',', ':'))
                                   + ',\n"alias":' + json.dumps(library['alias'], separators=(',', ':'))
                                   + ',\n"shards":' + json.dumps(json.loads((read / 'shards.json').read_text('utf-8')), separators=(',', ':')) + ',\n"items":[\n'
                                   + ',\n'.join(lines) + '\n],\n"others":[\n' + ',\n'.join(other_lines) + '\n]}\n', 'utf-8')
items_file['format'] = 3
lines = [f'{json.dumps(name)}:{json.dumps(item, separators=(",", ":"))}' for name, item in items_file['items'].items()]
(data / 'items.json').write_text('{"format":3,"items":{\n' + ',\n'.join(lines) + '\n}}\n', 'utf-8')


def picture(source):
    """An icon is a path in the planner's pages or a data URL."""
    try:
        if source.startswith('data:image/svg+xml,'):
            # The planner's own drawn pictures: rsvg-convert draws them, where it is installed.
            svg = urllib.parse.unquote(source.split(',', 1)[1]).encode()
            png = subprocess.run(['rsvg-convert', '-w', str(CELL), '-h', str(CELL)], input=svg, capture_output=True, check=True).stdout
            return Image.open(io.BytesIO(png))
        if source.startswith('data:'):
            return Image.open(io.BytesIO(base64.b64decode(source.split(',', 1)[1])))
        return Image.open(planner / 'src' / source.lstrip('/'))
    except (OSError, ValueError, subprocess.CalledProcessError):
        print('No picture for', source[:60])
        return Image.new('RGBA', (CELL, CELL))


def fit(image):
    """Fills a cell with the image and keeps its pixels sharp when it grows."""
    image = image.convert('RGBA')
    box = image.getbbox()
    if box is None:
        return image.resize((CELL, CELL))
    # Icons of one pixel art size stay on the pixel grid, others lose their empty edges.
    if image.width not in (16, 32) or image.height != image.width:
        image = image.crop(box)
    scale = CELL / max(image.size)
    size = (max(1, round(image.width * scale)), max(1, round(image.height * scale)))
    image = image.resize(size, Image.Resampling.NEAREST if scale > 1 and CELL % max(image.size) == 0 else Image.Resampling.LANCZOS)
    cell = Image.new('RGBA', (CELL, CELL))
    cell.paste(image, ((CELL - size[0]) // 2, (CELL - size[1]) // 2))
    return cell


rows = -(-len(sources) // COLUMNS)
atlas = Image.new('RGBA', (COLUMNS * CELL, rows * CELL))
for i, source in enumerate(sources):
    atlas.paste(fit(picture(source)), (i % COLUMNS * CELL, i // COLUMNS * CELL))
atlas.save(assets / 'textures/icons.png', optimize=True)
print(f'{len(entries)} items in the library, {len(sources)} icons, {atlas.size}')

# The HOTM Calculator's perks and builds, and the tables of the Player inspector, as the desktop planner has them.
for name in ('hotm.json', 'players.json'):
    (data / name).write_text(json.dumps(json.loads((read / name).read_text('utf-8')), ensure_ascii=False, separators=(',', ':')) + '\n', 'utf-8')


# The pages of the skills, bosses and areas, and the data credits. Their text loses the game's symbols and colors
# the way the desktop page shows it: a browser also joins spaces.
def clean(value):
    if isinstance(value, str):
        return re.sub(r'\s+', ' ', re.sub(r'[\ue000-\uf8ff]|§.', '', value)).strip()
    if isinstance(value, list):
        return [clean(x) for x in value]
    if isinstance(value, dict):
        return {k: clean(x) for k, x in value.items()}
    return value


guides = json.loads((read / 'guides.json').read_text('utf-8'))
guides.update(json.loads((read / 'guides-extra.json').read_text('utf-8')))
for key in ('skills', 'tables', 'cols', 'rift'):
    guides[key] = clean(guides[key])
(data / 'guides.json').write_text(json.dumps(guides, ensure_ascii=False, separators=(',', ':')) + '\n', 'utf-8')


# The Recipes menu of the side menu. Its Kat upgrades and projects are no game recipes, so export-data.js does not
# write them: they go into items.json here, as recipes of the types kat, shop and project.
nav = json.loads((read / 'recipes-nav.json').read_text('utf-8'))
items_file = json.loads((data / 'items.json').read_text('utf-8'))
items = items_file['items']
icons = json.loads((data / 'library.json').read_text('utf-8'))['nav']
menu = []
for category in nav:
    groups = []
    for group in category['groups']:
        entries = []
        for e in group['items']:
            entries.append([e['n'], e['t']])
            if e['n'] in items:
                continue
            parts = e['parts'] or []
            items[e['n']] = {
                'ids': [],
                'tier': (e['r'] or 'Common').upper(),
                'recipes': [{'type': {'Kat': 'kat', 'Shop': 'shop'}.get(e['m'], 'project'), 'slots': [p[0] for p in parts],
                             'counts': [p[1] for p in parts], 'count': 1, 'seconds': 0, 'note': e['x'] or None}],
                'icon': icons.get(e['n'] + e['t'], icons.get(e['n'], -1)),
            }
        groups.append({'name': group['name'], 'entries': entries})
    menu.append({'name': category['name'], 'groups': groups})


def compact(value):
    return json.dumps(value, ensure_ascii=False, separators=(',', ':'))


(data / 'items.json').write_text('{"format":' + str(items_file['format']) + ',"items":{\n'
                                 + ',\n'.join(compact(k) + ':' + compact(v) for k, v in items.items()) + '\n}}\n', 'utf-8')
(data / 'recipes.json').write_text(compact(menu), 'utf-8')
