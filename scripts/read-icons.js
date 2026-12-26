// Opens the desktop planner's page in Chromium and saves the icon it shows for every item, for make-assets.py.
//   node scripts/read-icons.js ../skyblock-planner build/icons.json
const fs = require('node:fs');
const http = require('node:http');
const path = require('node:path');
const { chromium } = require('playwright');

const [planner, out] = process.argv.slice(2);
const pages = path.resolve(planner, 'src');
const types = { '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html', '.png': 'image/png' };
const itemsFile = path.join(__dirname, '..', 'src', 'main', 'resources', 'planner-data', 'items.json');
const names = Object.keys(JSON.parse(fs.readFileSync(itemsFile, 'utf8')).items);

const server = http.createServer((request, response) => {
  const file = path.join(pages, decodeURIComponent(request.url.split('?')[0]));
  if (!fs.existsSync(file) || !fs.statSync(file).isFile()) return response.writeHead(404).end();
  response.writeHead(200, { 'content-type': types[path.extname(file)] ?? 'application/octet-stream' });
  response.end(fs.readFileSync(file));
});

server.listen(0, '127.0.0.1', async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage();
  await page.goto(`http://127.0.0.1:${server.address().port}/index.html`);
  const found = await page.evaluate((all) => {
    const source = (image) => (image ? image.getAttribute('src') : null);
    return all.map((name) => source(itemIcon(name)));
  }, names);
  fs.mkdirSync(path.dirname(out), { recursive: true });
  fs.writeFileSync(out, JSON.stringify(found));
  console.log(`${found.filter(Boolean).length} of ${names.length} item icons`);
  await browser.close();
  server.close();
});
