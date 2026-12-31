// Turns the desktop planner's data into the JSON files that the mod reads.
//   node scripts/export-data.js ../skyblock-planner
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const planner = process.argv[2] ?? path.join(__dirname, '..', '..', 'skyblock-planner');
const out = path.join(__dirname, '..', 'src', 'main', 'resources', 'planner-data');

const sandbox = {};
sandbox.window = sandbox;
vm.createContext(sandbox);
for (const file of ['guides.js', 'recipes.js']) {
  vm.runInContext(fs.readFileSync(path.join(planner, 'src', 'data', file), 'utf8'), sandbox);
}
const recipes = vm.runInContext('rec26', sandbox);
const guides = sandbox.GUIDES_DB;

// The planner writes INK_SACK-4 where the game writes INK_SACK:4.
const gameId = (id) => id.replace(/-(\d+)$/, ':$1');
const library = new Map();
for (const [id, item] of Object.entries(guides.items)) {
  if (!library.has(item.n)) library.set(item.n, { ids: [], tier: item.tier });
  library.get(item.n).ids.push(gameId(id));
}

const names = new Set(Object.keys(recipes));
for (const list of Object.values(recipes)) {
  for (const [, slots] of list) for (const slot of slots) if (slot) names.add(slot[0]);
}

const items = {};
for (const name of [...names].sort()) {
  const known = library.get(name);
  const item = { ids: known?.ids ?? [] };
  if (known?.tier) item.tier = known.tier.replace(' ', '_');
  const list = (recipes[name] ?? []).map(([type, slots, count, seconds, note]) => {
    // Slots without an item are null, so that the mod can draw the crafting grid.
    const recipe = { type, slots: slots.map((slot) => slot && slot[0]), counts: slots.map((slot) => (slot ? slot[1] : 0)), count };
    if (seconds) recipe.seconds = seconds;
    const requires = (note ?? '').replace(/^Requires:?\s*/, '');
    if (requires) recipe.requires = requires;
    return recipe;
  });
  if (list.length) item.recipes = list;
  items[name] = item;
}

fs.mkdirSync(out, { recursive: true });
const lines = Object.entries(items).map(([name, item]) => `${JSON.stringify(name)}:${JSON.stringify(item)}`);
fs.writeFileSync(path.join(out, 'items.json'), `{"format":2,"items":{\n${lines.join(',\n')}\n}}\n`);
console.log(`${names.size} items, ${Object.keys(recipes).length} with recipes`);

// The dye planner's armor, dyes and helmet skins, and its textures.
vm.runInContext(fs.readFileSync(path.join(planner, 'src', 'data', 'dye-armor.js'), 'utf8'), sandbox);
const { sets, skins, dyes } = sandbox.DYE_DATA;
const rows = (list) => `[\n${list.map((row) => JSON.stringify(row)).join(',\n')}\n]`;
fs.writeFileSync(path.join(out, 'dyes.json'), `{"sets":${rows(sets)},\n"skins":${rows(skins)},\n"dyes":${rows(dyes)}}\n`);
for (const name of ['dye-armor.png', 'dye-heads.png']) fs.copyFileSync(path.join(planner, 'src', 'images', name), path.join(out, name));
console.log(`${sets.length} armor sets, ${dyes.length} dyes`);
