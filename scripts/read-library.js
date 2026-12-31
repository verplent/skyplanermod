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
  // The trails of the Mining page, read as the page builds them, and their pictures drawn from the page's vector art.
  const trails = await page.evaluate(TRAILS);
  const trailsExtra = await page.evaluate(TRAILS_EXTRA);
  const trailIcons = await page.evaluate(TRAIL_ICONS);
  const nucleus = await page.evaluate(NUCLEUS);
  const pages = await page.evaluate(PAGES);
  // The Dye Planner's dyes, armor sets, their colors and the helmet skins, from js/planner.js.
  const dyes = await page.evaluate(() => ({ dyes: dpDyes, sets: dpSets, base: dpBase, skins: dpSkinGroups }));
  const shards = await page.evaluate(() => Object.fromEntries(GUIDES_DB.shards.attributes.map((s) => [s.internalName, s.bazaarName])));
  fs.mkdirSync(out, { recursive: true });
  fs.writeFileSync(path.join(out, 'trails.json'), JSON.stringify(trails));
  fs.writeFileSync(path.join(out, 'nucleus.json'), JSON.stringify(nucleus));
  fs.writeFileSync(path.join(out, 'pages.json'), JSON.stringify(pages));
  fs.writeFileSync(path.join(out, 'shards.json'), JSON.stringify(shards));
  fs.writeFileSync(path.join(out, 'dyes.json'), JSON.stringify(dyes));
  // The Recipes menu, with the parts of the pets and projects in it, which are no game recipes.
  const recipesNav = await page.evaluate(() =>
    [...document.getElementById('nav').children].map((details) => {
      const category = { name: details.querySelector('summary').innerText.replace(/ · \d+$/, ''), groups: [] };
      let group = null;
      for (const e of details.children) {
        if (e.tagName === 'SUMMARY') continue;
        if (e.classList.contains('group')) category.groups.push((group = { name: e.innerText, items: [] }));
        else if (e.tagName === 'BUTTON') {
          if (!group) category.groups.push((group = { name: '', items: [] }));
          const name = e.dataset.plannerItem;
          group.items.push({ n: name, t: e.querySelector('.navmeta')?.innerText || '', r: e.querySelector('.navname')?.dataset.rarity || '',
            m: D[name]?.method || '', x: D[name]?.extra || '', parts: R[name] || null });
        }
      }
      return category;
    }));
  fs.writeFileSync(path.join(out, 'recipes-nav.json'), JSON.stringify(recipesNav));
  fs.writeFileSync(path.join(out, 'trails-extra.json'), JSON.stringify(trailsExtra));
  fs.writeFileSync(path.join(out, 'trail-icons.json'), JSON.stringify(trailIcons));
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

function TRAILS() {
  const leaf = (x) => x.items ? { name: x.name, diff: x.diff, items: x.items.map(leaf) } : Object.fromEntries(Object.entries(x).filter(([k, v]) => v !== undefined && !(Array.isArray(v) && !v.length) && v !== ''));
  const modes = ['speed', 'fortune', ...Object.keys(v7ExtraLabels)];
  const out = { labels: Object.fromEntries(modes.map((m) => [m, v7Labels[m]])), stats: v7ExtraStats, groups: {}, cond: {}, temp: {}, refs: {},
    gear: Object.keys(s78OriginalGroups).filter((m) => m !== 'essence'), tools: s78Tools, armors: s78Armors, drill: v7Drill,
    armorNames: Object.fromEntries(s78Armors.filter((a) => a !== 'None').map((a) => [a, s78ArmorNames(a)])), toolPlans: v7ToolPlans.map(leaf), meta: {} };
  for (const m of modes) {
    out.groups[m] = (s78OriginalGroups[m] || v7Groups[m]).map(leaf);
    out.cond[m] = (v7ExtraCond[m] || []).map(leaf);
    out.temp[m] = v7Temp[m] || [];
    out.refs[m] = v73Refs[m] || [];
  }
  for (const [n, v] of v7Meta) out.meta[n] = v;
  out.accessories = progression.accessories(V7A);
  out.shards = progression.shards(V7H);
  const names = (x) => x.items ? [x.name, ...x.items.flatMap(names)] : [x.name];
  const all = new Set([...modes.flatMap((m) => [...out.groups[m], ...out.cond[m]]).flatMap(names), ...V7A.map((a) => a[0]), ...V7H.map((h) => h[0] + ' Shard')]);
  out.links = Object.fromEntries([...all].map((n) => [n, mobCatalog.find((m) => m.n.toLowerCase() === n.toLowerCase()) ? 'mob' : D[n] ? 'recipe' : '']));
  return out;
}

function TRAILS_EXTRA() {
  const names = new Set();
  const walk = (x) => { names.add(x.name); (x.items || []).forEach(walk); };
  for (const m of Object.keys(v7Labels)) {
    (s78OriginalGroups[m] || v7Groups[m] || []).forEach(walk);
    (v7ExtraCond[m] || []).forEach(walk);
    (v7Temp[m] || []).forEach((n) => names.add(n));
  }
  v7ToolPlans.forEach(walk);
  s78Tools.forEach((n) => names.add(n));
  s78Armors.forEach((n) => names.add(n));
  for (const a of V7A) names.add(a[0]);
  for (const h of V7H) { names.add(h[0] + ' Shard'); names.add(h[1]); }
  for (const r of Object.values(s78Fusion)) for (const x of r) { names.add(x[0] + ' Shard'); names.add(x[2] + ' Shard'); }
  for (const m of mobCatalog) for (const d of m.drops) names.add(d.name);
  names.add('Ice Essence');
  names.add('Crimson Essence');
  const icons = {};
  for (const n of names) { const s = itemIcon(n)?.getAttribute?.('src'); if (s) icons[n] = s; }
  const mobs = mobCatalog.map((m) => { const i = mobIcon(m); return { ...m, icon: i.tagName === 'IMG' ? i.getAttribute('src') : null, symbol: i.tagName === 'IMG' ? null : i.textContent }; });
  return { icons, mobs, spawns: s78MobSpawns, levels: s78Levels, fusion: s78Fusion, colors: s78Colors };
}

async function TRAIL_ICONS() {
  const toPng = async (node) => {
    if (node.tagName.toLowerCase() === 'img') return node.getAttribute('src');
    const c = document.createElement('canvas');
    c.width = c.height = 64;
    const g = c.getContext('2d');
    const vb = (node.getAttribute('viewBox') || '0 0 32 32').split(/\s+/).map(Number);
    g.scale(64 / vb[2], 64 / vb[3]);
    g.translate(-vb[0], -vb[1]);
    for (const el of node.querySelectorAll('path,rect,circle,ellipse,polygon')) {
      const fill = el.getAttribute('fill') || getComputedStyle(el).fill;
      g.globalAlpha = +(el.getAttribute('opacity') || 1);
      g.fillStyle = fill === 'currentColor' ? getComputedStyle(node).color : fill;
      const t = el.tagName.toLowerCase();
      if (t === 'path') g.fill(new Path2D(el.getAttribute('d')));
      else if (t === 'rect') g.fillRect(+el.getAttribute('x') || 0, +el.getAttribute('y') || 0, +el.getAttribute('width'), +el.getAttribute('height'));
      else if (t === 'circle' || t === 'ellipse') { g.beginPath(); g.ellipse(+el.getAttribute('cx'), +el.getAttribute('cy'), +(el.getAttribute('r') || el.getAttribute('rx')), +(el.getAttribute('r') || el.getAttribute('ry')), 0, 0, 7); g.fill(); }
      else if (t === 'polygon') { const p = el.getAttribute('points').trim().split(/[\s,]+/).map(Number); g.beginPath(); g.moveTo(p[0], p[1]); for (let i = 2; i < p.length; i += 2) g.lineTo(p[i], p[i + 1]); g.fill(); }
    }
    return c.toDataURL('image/png');
  };
  const icons = {};
  for (const b of document.querySelectorAll('#trailsMenu button')) { const f = b.querySelector('.v713-icon .v713-front'); if (f) icons[b.innerText.trim().replace(/›$/, '').trim()] = await toPng(f); }
  for (const b of document.querySelectorAll('#v713Quick button')) { const f = b.querySelector('.v713-icon .v713-front'); const t = b.querySelector('strong').textContent; if (f && !icons[t]) icons[t] = await toPng(f); }
  return icons;
}

function NUCLEUS() {
  const order = [...document.getElementById('nucItem').options].map((o) => o.value);
  return { order, loot: Object.fromEntries(order.map((n) => [n, LOOT[n]])), icons: Object.fromEntries(order.map((n) => [n, itemIcon(n)?.getAttribute?.('src') || null])) };
}

// Kat's pets and what each upgrade needs, and the Museum's donations, as js/kat.js and js/museum.js build them.
function PAGES() {
  const { items } = window.GUIDES_DB;
  const petOrder = progression.sortBy(Object.keys(KAT_PETS), (pet) => [progression.libraryPlace.get(Object.values(KAT_PETS[pet].rarities)[0].id) ?? Infinity]);
  const idOf = (name) => { const id = itemValues.idOf(name); return id && items[id] ? id : null; };
  const materials = {};
  for (const pet of petOrder) for (const row of Object.values(KAT_PETS[pet].rarities)) for (const [name] of (row.kat?.[2] || [])) materials[name] = idOf(name);
  const clean = (n) => n.replace(/§./g, '');
  const words = (id) => id.toLowerCase().replaceAll('_', ' ').replace(/(^| )\w/g, (l) => l.toUpperCase());
  const SET_NAMES = { ARACHNE: "Arachne's Armor", ARMOR_OF_THE_PACK: 'Armor of the Pack', ARMOR_OF_YOG: 'Armor of Yog', BLOSSOM: 'Blossom Set', CHEAP_TUXEDO: 'Cheap Tuxedo',
    DIVER: "Diver's Armor", ELEGANT_TUXEDO: 'Elegant Tuxedo', FANCY_TUXEDO: 'Fancy Tuxedo', CRIMSON_HUNTER: 'Crimson Hunter Set', DIVAN: "Divan's Armor",
    DIVAN_EQUIPMENT: 'Pendant of Divan', ELEANOR: "Eleanor's Armor", END: 'Ender Armor', FARM_ARMOR: 'Haymaker Armor', FARM_SUIT: 'Farmhand Armor', FINWAVE: 'Finwave Set',
    FISHERMAN: 'Fisherman Set', FLAME_BREAKER: 'Flamebreaker Armor', FROZEN: 'Frozen Amulet', GEMSTONE: 'Gemstone Equipment', GILLSPLASH: 'Gillsplash Set',
    GROWTH: 'Armor of Growth', HONEYCOMB: 'Honeycomb Necklace', ICHTHYIC: 'Ichthyic Set', LOTUS: 'Peony Set', MANGROVE: 'Mangrove Equipment', MELON: 'Tater Armor',
    MINER_OUTFIT: 'Prospector Armor', MITHRIL: 'Mithril Equipment', MOLTEN: 'Molten Set', PARTY: 'Party Equipment', PERFECT_TIER_12: 'Perfect Armor - Tier XII',
    PERFECT_TIER_13: 'Perfect Armor - Tier XIII', PESTHUNTER: "Pesthunter's Set", POWER_WITHER: "Necron's Armor", PUMPKIN: 'Sprout Armor', ROSETTA: "Rosetta's Armor",
    SALMON_NEW: 'Salmon Armor', SEYMOUR: "Seymour's Special Armor", SPECKLED: 'Speckled Equipment', SPEED_WITHER: "Maxor's Armor", TANK_MINER: 'Miner Armor',
    TANK_WITHER: "Goldor's Armor", TITANIUM: 'Titanium Equipment', VANQUISHED: 'Vanquisher Set', WISE_WITHER: "Storm's Armor" };
  const SET_XP = { SPONGE: 5 };
  const donations = new Map();
  for (const [id, { museum_data: museum }] of Object.entries(items)) {
    if (!museum) continue;
    const sets = museum.armor_set_donation_xp;
    for (const [key, xp] of Object.entries(sets || { [id]: museum.donation_xp })) {
      if (!donations.has(key)) donations.set(key, { key, name: !sets ? clean(items[id].n) : SET_NAMES[key] || `${words(key.replace(/_ARMOR$/, ''))} Armor`, set: Boolean(sets), category: museum.category, xp: 0, ids: [], upper: null });
      const d = donations.get(key);
      d.xp = SET_XP[key] ?? Math.max(d.xp, xp);
      d.ids.push(id);
      d.upper ??= museum.parent?.[key] || null;
    }
  }
  for (const d of donations.values()) {
    if (!donations.has(d.upper)) d.upper = null;
    d.ids = progression.sortBy(d.ids, (id) => [progression.libraryPlace.get(id) ?? Infinity]);
  }
  const inOrder = progression.sortBy([...donations.values()], ({ ids, xp }) => [progression.libraryPlace.get(ids[0]) ?? Infinity, xp]);
  return { kat: { order: petOrder, pets: KAT_PETS, materials },
    museum: { donations: inOrder.map((d) => ({ ...d, slots: d.ids.map((id) => items[id].category) })) } };
}
