"""Makes the mod's icons and fonts from the desktop planner and the Inter font.

    pip install pillow
    npm install --no-save playwright
    node scripts/read-icons.js ../skyblock-planner build/icons.json
    python scripts/make-assets.py ../skyblock-planner /usr/share/fonts/opentype/inter build/icons.json

Run scripts/export-data.js first: the icons are in the order of the items in items.json.
"""
import base64
import io
import json
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

planner, inter = Path(sys.argv[1]), Path(sys.argv[2])
root = Path(__file__).parent.parent
assets = root / 'src/client/resources/assets/skyblock-planner'
data = root / 'src/main/resources/planner-data'
CELL = 48
COLUMNS = 60

found = json.loads(Path(sys.argv[3]).read_text('utf-8'))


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


def picture(source):
    """An icon is a path in the planner's pages or a data URL."""
    if source is None:
        return Image.new('RGBA', (CELL, CELL))
    if source.startswith('data:'):
        return Image.open(io.BytesIO(base64.b64decode(source.split(',', 1)[1])))
    return Image.open(planner / 'src' / source.lstrip('/'))


items = json.loads((data / 'items.json').read_text('utf-8'))['items']
cells = [picture(source) for source in found]
rows = -(-len(cells) // COLUMNS)
atlas = Image.new('RGBA', (COLUMNS * CELL, rows * CELL))
for i, image in enumerate(cells):
    atlas.paste(fit(image), (i % COLUMNS * CELL, i // COLUMNS * CELL))
(assets / 'textures').mkdir(parents=True, exist_ok=True)
atlas.save(assets / 'textures/icons.png', optimize=True)
print(f'{len(cells)} icons, {atlas.size}')


# Bitmap fonts, one per pixel size, so that the letters are sharp. The game's own support for font files uses FreeType,
# which can crash the game on Linux when it quits.
ROW = 32
letters = sorted({chr(c) for c in range(33, 127)} | set('×…–—’') | {c for name in items for c in name if c != ' '})
rows = [''.join(letters[i:i + ROW]).ljust(ROW, '\0') for i in range(0, len(letters), ROW)]
(assets / 'textures/font').mkdir(exist_ok=True)
(assets / 'font').mkdir(exist_ok=True)
for name, weight, normal in (('regular', 'Regular', 12), ('semibold', 'SemiBold', 12), ('semibold', 'SemiBold', 14)):
    for size in (round(normal * scale) for scale in (1, 1.5, 2, 3)):
        font = ImageFont.truetype(str(inter / f'Inter-{weight}.otf'), size)
        ascent, descent = font.getmetrics()
        width, height = 2 * size, ascent + descent
        sheet = Image.new('RGBA', (ROW * width, len(rows) * height))
        for y, row in enumerate(rows):
            for x, letter in enumerate(row.rstrip('\0')):
                cell = Image.new('L', (width, height))
                ImageDraw.Draw(cell).text((0, 0), letter, 255, font)
                # The game makes a letter one wider than what it can see of it. This pixel is too faint for anyone else.
                end = max(0, round(font.getlength(letter)) - 2)
                cell.putpixel((end, 0), max(1, cell.getpixel((end, 0))))
                white = Image.new('RGBA', (width, height), 'white')
                white.putalpha(cell)
                sheet.paste(white, (x * width, y * height))
        file = f'{name}_{size}'
        sheet.save(assets / f'textures/font/{file}.png', optimize=True)
        (assets / f'font/{file}.json').write_text(json.dumps({'providers': [
            {'type': 'space', 'advances': {' ': round(font.getlength(' '))}},
            {'type': 'bitmap', 'file': f'skyblock-planner:font/{file}.png', 'height': height, 'ascent': ascent, 'chars': rows},
            {'type': 'reference', 'id': 'minecraft:default'},
        ]}, indent=1) + '\n')
