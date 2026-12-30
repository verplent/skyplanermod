"""Makes the mod's fonts from Noto Sans, which the desktop planner shows on Linux. Symbols it lacks, like ◆ and ✓, come
from Noto Sans Math.

    pip install pillow fonttools
    python scripts/make-fonts.py /usr/share/fonts/noto

Run scripts/make-library.py first: the fonts have the letters of all names and texts in the library.

The fonts are bitmaps, one per pixel size, so that the letters are sharp. The game's own support for font files uses
FreeType, which can crash the game on Linux when it quits. Ui.java picks the size.
"""
import json
import sys
from pathlib import Path

from fontTools.ttLib import TTFont
from PIL import Image, ImageDraw, ImageFont

noto = Path(sys.argv[1])
root = Path(__file__).parent.parent
assets = root / 'src/client/resources/assets/skyblock-planner'
data = root / 'src/main/resources/planner-data'
# The sizes of the desktop planner's text, and the scales of Ui.java up to 2. Larger screens grow the size for 2.
SIZES = (10, 12, 13, 14, 16, 20, 28)
SCALES = (1, 1.5, 2)
WEIGHTS = (('regular', 'Regular'), ('medium', 'Medium'), ('bold', 'Bold'))
ROW = 32

texts = []
items = json.loads((data / 'items.json').read_text('utf-8'))['items']
texts += items.keys()
library = json.loads((data / 'library.json').read_text('utf-8'))
for entry in library['items'] + library['others']:
    texts.append(entry['n'])
    texts += entry.get('l', [])
    texts.append(entry.get('hint', ''))
wanted = sorted({chr(c) for c in range(33, 127)} | set('×…–—’→·◇◆▾▴▸✓‹›%') | {c for text in texts for c in text if not c.isspace()})

for f in (assets / 'font').glob('*.json'):
    f.unlink()
for f in (assets / 'textures/font').glob('*.png'):
    f.unlink()
(assets / 'textures/font').mkdir(parents=True, exist_ok=True)
(assets / 'font').mkdir(exist_ok=True)
sizes = sorted({round(size * scale) for size in SIZES for scale in SCALES})
for name, weight in WEIGHTS:
    path = str(noto / f'NotoSans-{weight}.ttf')
    has = TTFont(path).getBestCmap()
    symbols = str(noto / 'NotoSansMath-Regular.ttf')
    has_symbol = TTFont(symbols).getBestCmap()
    # Letters that neither has come from the game's own font.
    letters = [c for c in wanted if ord(c) in has or ord(c) in has_symbol]
    rows = [''.join(letters[i:i + ROW]).ljust(ROW, '\0') for i in range(0, len(letters), ROW)]
    for size in sizes:
        font = ImageFont.truetype(path, size)
        symbol = ImageFont.truetype(symbols, size)
        ascent, descent = font.getmetrics()
        # The baselines of the two fonts on the same line.
        drop = ascent - symbol.getmetrics()[0]
        width, height = 2 * size, ascent + descent
        sheet = Image.new('RGBA', (ROW * width, len(rows) * height))
        for y, row in enumerate(rows):
            for x, letter in enumerate(row.rstrip('\0')):
                cell = Image.new('L', (width, height))
                face = font if ord(letter) in has else symbol
                ImageDraw.Draw(cell).text((0, 0 if face is font else drop), letter, 255, face)
                # The game makes a letter one wider than what it can see of it. This pixel is too faint for anyone else.
                end = max(0, min(width - 1, round(face.getlength(letter)) - 2))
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
    print(name, len(letters), 'letters')
print('sizes', sizes)
