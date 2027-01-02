// Asks Hypixel what the Bazaar sells and what nobody can auction, and writes it for the button on an item's page that
// looks the item up. Run it again after new items came into the library.
//   node scripts/make-market.js
const fs = require('node:fs');
const path = require('node:path');
const { execFileSync } = require('node:child_process');

const out = path.join(__dirname, '..', 'src', 'main', 'resources', 'planner-data', 'market.json');

// curl, because fetch ignores the system's proxy.
const get = (name) => JSON.parse(execFileSync('curl', ['-sSf', `https://api.hypixel.net/v2/${name}`], { maxBuffer: 1 << 28 }));

const bazaar = Object.keys(get('skyblock/bazaar').products).sort();
const unsold = get('resources/skyblock/items').items
  .filter((item) => item.soulbound || item.can_auction === false || (item.origin === 'RIFT' && !item.rift_transferrable))
  .map((item) => item.id.replaceAll(':', '-'))
  // All enchanted books share this id, whatever is in them.
  .filter((id) => id !== 'ENCHANTED_BOOK')
  .sort();
fs.writeFileSync(out, `${JSON.stringify({ bazaar, unsold })}\n`);
console.log(`${bazaar.length} Bazaar products, ${unsold.length} items that are not sold`);
