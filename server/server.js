// Live location relay. Holds only encrypted points, in memory, for a few hours.
// The key is in the link after '#', which browsers never send here.
const http = require('http'), fs = require('fs'), path = require('path'), crypto = require('crypto');

const KEEP_MS = 6 * 3600e3, MAX_POINTS = 300, MAX_SESSIONS = 500, MAX_VIEWERS = 20, MAX_BODY = 1024;
const sessions = new Map(); // id -> { points: [{d, at}], viewers: Set, ended, seen }
const FILES = {
  '/': ['index.html', 'text/html; charset=utf-8'],
  '/leaflet.js': ['leaflet.js', 'text/javascript'],
  '/leaflet.css': ['leaflet.css', 'text/css'],
  '/live.js': ['live.js', 'text/javascript'],
  '/style.css': ['style.css', 'text/css'],
};
const read = f => fs.readFileSync(path.join(__dirname, 'public', f));
for (const k in FILES) FILES[k] = { body: read(FILES[k][0]), type: FILES[k][1] };
const livePage = read('live.html');

const HEADERS = {
  'X-Content-Type-Options': 'nosniff',
  'X-Frame-Options': 'DENY',
  'Referrer-Policy': 'strict-origin', // the map tiles need to know the site, never the link
  'Strict-Transport-Security': 'max-age=31536000',
  'Content-Security-Policy': "default-src 'self'; img-src 'self' data: https://tile.openstreetmap.org; style-src 'self' 'unsafe-inline'",
};
function reply(res, code, type, body, extra) {
  res.writeHead(code, { ...HEADERS, 'Content-Type': type, 'Cache-Control': 'no-cache', ...extra });
  res.end(body);
}
const event = (name, data) => `event: ${name}\ndata: ${JSON.stringify(data)}\n\n`;

function post(req, res, id) {
  // Only the phone knows the secret that this id was made from.
  const secret = String(req.headers['x-key'] || '');
  if (crypto.createHash('sha256').update(secret).digest('base64url').slice(0, 16) !== id) return reply(res, 403, 'text/plain', 'no');
  const parts = []; let size = 0;
  req.on('data', b => {
    size += b.length;
    if (size > MAX_BODY) { reply(res, 413, 'text/plain', 'too big'); req.destroy(); } else parts.push(b);
  });
  req.on('end', () => {
    if (size > MAX_BODY) return;
    let s = sessions.get(id);
    if (!s) {
      if (sessions.size >= MAX_SESSIONS) {
        const idle = [...sessions].filter(([, v]) => !v.viewers.size).sort((a, b) => a[1].seen - b[1].seen)[0];
        if (!idle) return reply(res, 503, 'text/plain', 'full');
        sessions.delete(idle[0]);
      }
      sessions.set(id, s = { points: [], viewers: new Set(), ended: false, seen: 0 });
    }
    s.seen = Date.now();
    s.ended = req.headers['x-end'] === '1';
    let out;
    if (size) {
      const p = { d: Buffer.concat(parts).toString('base64'), at: s.seen };
      s.points.push(p);
      if (s.points.length > MAX_POINTS) s.points.shift();
      out = event('point', { ...p, now: s.seen });
    }
    if (s.ended) out = (out || '') + event('end', {});
    if (out) for (const v of s.viewers) v.write(out);
    reply(res, 204, 'text/plain');
  });
}

function watch(req, res, id) {
  let s = sessions.get(id);
  if (!s) return reply(res, 404, 'text/plain', 'unknown');
  if (s.viewers.size >= MAX_VIEWERS) return reply(res, 429, 'text/plain', 'too many viewers');
  res.writeHead(200, { ...HEADERS, 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-store', 'X-Accel-Buffering': 'no' });
  res.write('retry: 2000\n\n' + event('history', { points: s.points, now: Date.now(), ended: s.ended }));
  s.viewers.add(res);
  res.on('close', () => s.viewers.delete(res));
}

const server = http.createServer((req, res) => {
  const url = req.url.split('?')[0];
  const api = /^\/api\/([\w-]{16})(\/events)?$/.exec(url);
  if (api && req.method === 'POST' && !api[2]) return post(req, res, api[1]);
  if (api && req.method === 'GET' && api[2]) return watch(req, res, api[1]);
  if (req.method !== 'GET' && req.method !== 'HEAD') return reply(res, 405, 'text/plain', 'no');
  if (url === '/health') return reply(res, 200, 'text/plain', 'ok');
  if (/^\/t\/[\w-]{16}$/.test(url)) return reply(res, 200, 'text/html; charset=utf-8', livePage, { 'X-Robots-Tag': 'noindex' });
  if (FILES[url]) return reply(res, 200, FILES[url].type, FILES[url].body);
  reply(res, 404, 'text/plain', 'Not found');
});
setInterval(() => {
  const old = Date.now() - KEEP_MS;
  for (const [id, s] of sessions) {
    if (s.seen < old) { for (const v of s.viewers) v.end(); sessions.delete(id); } else for (const v of s.viewers) v.write(': hi\n\n');
  }
}, 15000).unref();
server.listen(process.env.PORT || 8080, () => console.log('live relay up'));
