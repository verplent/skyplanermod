// Opens the desktop planner's page in Chromium and saves its item library, the icons it shows, its side menu, the
// HOTM Calculator and the Player inspector's tables, for make-library.py.
//   node scripts/read-library.js ../skyblock-planner build
const fs = require('node:fs');
const http = require('node:http');
const path = require('node:path');
const { chromium } = require('playwright');

const [planner, out] = process.argv.slice(2);
const pages = path.resolve(planner, 'src');
const types = { '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html', '.png': 'image/png', '.webp': 'image/webp', '.json': 'application/json' };

// The library keeps its functions to itself. The page that is served hands them out, the file stays as it is.
const end = 'render();\n})();\n';
function serve(file) {
  const bytes = fs.readFileSync(file);
  if (path.basename(file) !== 'guides.js') return bytes;
  const text = bytes.toString('utf8');
  if (!text.endsWith(end)) throw new Error('guides.js changed, read-library.js has to learn the new end of it');
  return text.slice(0, -end.length) + 'render();\nwindow.__lib = { find, onePet, real, items, pic };\n})();\n';
}

const server = http.createServer((request, response) => {
  const file = path.join(pages, decodeURIComponent(request.url.split('?')[0]));
  if (!file.startsWith(pages) || !fs.existsSync(file) || !fs.statSync(file).isFile()) return response.writeHead(404).end();
  response.writeHead(200, { 'content-type': types[path.extname(file)] ?? 'application/octet-stream' });
  response.end(serve(file));
});

server.listen(0, '127.0.0.1', async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage();
  await page.goto(`http://127.0.0.1:${server.address().port}/index.html`);
  await page.waitForFunction(() => window.__lib);
  const library = await page.evaluate(() => {
    const L = window.__lib;
    const order = L.onePet(L.find(''), L.real(''));
    const source = (id) => L.pic(id).getAttribute('src');
    const raw = (id) => {
      const item = { ...L.items[id] };
      delete item.m;
      return item;
    };
    const rift = (id) => window.RIFT_OBTAINING?.[id] ?? null;
    const listed = new Set(order);
    const extra = {};
    for (const id of Object.keys(L.items)) if (!listed.has(id)) extra[id] = { ...raw(id), icon: source(id), rift: rift(id) };
    const nav = [...document.querySelectorAll('aside button')]
      .map((button) => [button.textContent.trim().replace(/\s+/g, ' '), button.querySelector('img')?.getAttribute('src') ?? null])
      .filter((entry) => entry[1]);
    return {
      order: order.map((id) => ({ id, ...raw(id), icon: source(id), rift: rift(id) })),
      extra,
      alias: window.GUIDES_DB.alias,
      nav,
      logo: document.querySelector('aside img')?.getAttribute('src'),
    };
  });
  // The icons of the recipes' items, by name.
  const recipeIcons = await page.evaluate(() => {
    const names = new Set(Object.keys(rec26));
    for (const recipes of Object.values(rec26)) for (const recipe of recipes) for (const slot of recipe[1]) if (slot) names.add(slot[0]);
    const found = {};
    for (const name of names) found[name] = itemIcon(name)?.getAttribute('src') ?? null;
    return found;
  });
  // The HOTM Calculator: its perks, the effect of every level and the recommended builds, worked out as the page does.
  const hotm = await page.evaluate(() => {
    const perks = HOTM.map((n) => ({ tier: n.t, x: n.x, name: n.name, max: n.max, exp: n.exp, kind: n.kind, powder: n.p }));
    const effects = {};
    for (const n of HOTM) {
      const effect = h711Effects[n.name];
      const top = n.kind === 'ability' ? 3 : n.kind === 'core' ? 10 : n.max;
      if (effect) effects[n.name] = Array.from({ length: top }, (_, i) => effect(i + 1));
    }
    const presets = V710_PRESETS.map((p) => {
      const b = V710_BUILDS[p.id];
      return { id: p.id, name: p.name, ability: p.ability, goal: p.goal, source: p.source, extra: p.extra, levels: b.h, goals: [...b.goals], skipped: b.skipped, total: b.total };
    });
    return { tokens: HTOK, root: HROOT, core: HCORE, powders: HPOW, coreCost: HCORECOST, perks, effects, presets };
  });
  // What the Player inspector counts levels with, and the collections.
  const players = await page.evaluate(() => {
    const G = window.GUIDES_DB;
    return {
      skills: Object.fromEntries(Object.entries(G.skills).map(([id, s]) => [id, { name: s.name, sums: s.levels.map((l) => l.totalExpRequired) }])),
      cata: G.cata,
      bosses: Object.fromEntries(Object.entries(G.bosses).map(([k, v]) => [k, { sums: v[0], tiers: v[1].length }])),
      cols: Object.values(G.cols).map((c) => ({ name: c.name, items: Object.fromEntries(Object.entries(c.items).map(([id, i]) => [id, i.name])) })),
    };
  });
  // The pages of the skills, bosses and areas: guides.js keeps their texts to itself, so they are read from its source.
  const guides = await page.evaluate(async () => {
    const src = await (await fetch('js/guides.js')).text();
    const start = src.indexOf('names={') + 6;
    let depth = 0, end = start;
    for (let i = start; i < src.length; i++) {
      if (src[i] === '{') depth++;
      else if (src[i] === '}' && !--depth) { end = i + 1; break; }
    }
    const names = Function('return ' + src.slice(start, end))();
    const db = window.GUIDES_DB;
    return {
      names, skills: db.skills, bosses: db.bosses, cata: db.cata, tables: db.tables, cols: db.cols, rift: db.rift,
      shards: { attribute_levelling: db.shards.attribute_levelling, attributes: db.shards.attributes.map((a) => ({ displayName: a.displayName, rarity: a.rarity,
        internalName: a.internalName, abilityName: a.abilityName, alignment: a.alignment, shardId: a.shardId })) },
      apiCount: db.apiCount, date: db.date,
    };
  });
  const guidesExtra = await page.evaluate(() => {
    const recipes = {};
    for (const [n, v] of Object.entries(D)) if (v.cat) (recipes[v.cat] ??= []).push(n);
    const quick = [...document.querySelectorAll('#v713Quick button')].map((b) => [b.querySelector('strong').textContent, b.querySelector('small').textContent,
      [...b.querySelector('.v713-icon').classList].find((c) => c !== 'v713-icon').replace('v713-', '')]);
    return { recipes, quick };
  });
  fs.mkdirSync(out, { recursive: true });
  fs.writeFileSync(path.join(out, 'guides.json'), JSON.stringify(guides));
  fs.writeFileSync(path.join(out, 'guides-extra.json'), JSON.stringify(guidesExtra));
  fs.writeFileSync(path.join(out, 'hotm.json'), JSON.stringify(hotm));
  fs.writeFileSync(path.join(out, 'players.json'), JSON.stringify(players));
  fs.writeFileSync(path.join(out, 'library.json'), JSON.stringify(library));
  fs.writeFileSync(path.join(out, 'recipe-icons.json'), JSON.stringify(recipeIcons));
  console.log(`${library.order.length} items in the library, ${Object.keys(recipeIcons).length} recipe items`);
  await browser.close();
  server.close();
});
