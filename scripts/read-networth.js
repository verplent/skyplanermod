// Writes src/main/resources/planner-data/networth.json: the tables of skyhelper-networth that Networth.java uses.
// Run it in a folder where `npm install skyhelper-networth@2.13.0` was run: node read-networth.js <the mod's folder>
const fs = require('fs');
const path = require('path');

const out = {};
for (const file of ['applicationWorth', 'misc', 'pets', 'prestiges', 'reforges']) {
  for (const [key, value] of Object.entries(require(`skyhelper-networth/constants/${file}`))) {
    out[key] = value instanceof Set ? [...value] : value;
  }
}
const target = path.join(process.argv[2] || '.', 'src/main/resources/planner-data/networth.json');
fs.writeFileSync(target, JSON.stringify(out));
console.log(`Wrote ${Object.keys(out).length} tables to ${target}`);
