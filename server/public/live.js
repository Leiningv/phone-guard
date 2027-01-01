const $ = id => document.getElementById(id), id = location.pathname.split('/')[2];
const bytes = b64 => Uint8Array.from(atob(b64.replace(/-/g, '+').replace(/_/g, '/')), c => c.charCodeAt(0));
const map = L.map('map', { zoomControl: false }).setView([40.7, -74], 10);
L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '© OpenStreetMap' }).addTo(map);
let key, dot, ring, trail, last, follow = true, ended = false, skew = 0, frame, chain = Promise.resolve();

const show = (title, facts, cls) => { $('title').textContent = title; $('facts').textContent = facts; $('status').className = 'status ' + (cls || ''); };
const ago = s => s < 60 ? Math.round(s) + ' sec ago' : s < 3600 ? Math.round(s / 60) + ' min ago' : Math.round(s / 360) / 10 + ' hours ago';

async function open(p) {
  const b = bytes(p.d);
  const o = JSON.parse(new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: b.slice(0, 12) }, key, b.slice(12))));
  o.sent = p.at; o.fix = p.at - o.age * 1000;
  return o;
}
function glide(to) {
  cancelAnimationFrame(frame);
  const from = dot.getLatLng(), t0 = performance.now();
  (function step(t) {
    const k = Math.min(1, Math.max(0, (t - t0) / 900)), at = [from.lat + (to[0] - from.lat) * k, from.lng + (to[1] - from.lng) * k];
    dot.setLatLng(at); ring.setLatLng(at);
    if (follow) map.panTo(at, { animate: false });
    if (k < 1) frame = requestAnimationFrame(step);
  })(t0);
}
function place(o, jump) {
  const at = [o.lat, o.lon];
  if (!dot) {
    ring = L.circle(at, { radius: o.acc, color: '#1b66e5', weight: 1, fillOpacity: .12 }).addTo(map);
    trail = L.polyline([], { color: '#1b66e5', weight: 4, opacity: .6 }).addTo(map);
    dot = L.marker(at, { icon: L.divIcon({ className: '', html: '<div class="me"></div>', iconSize: [22, 22] }), alt: 'Phone' }).addTo(map);
    map.setView(at, 17); $('buttons').hidden = false;
  }
  if (!last || last.lat !== o.lat || last.lon !== o.lon) trail.addLatLng(at);
  ring.setRadius(o.acc); last = o;
  jump ? (dot.setLatLng(at), ring.setLatLng(at), follow && map.setView(at, map.getZoom())) : glide(at);
  $('go').href = `https://www.google.com/maps/dir/?api=1&destination=${o.lat},${o.lon}`;
  tick();
}
function tick() {
  if (!last) return;
  const now = Date.now() + skew, quiet = (now - last.sent) / 1000, fix = (now - last.fix) / 1000;
  const facts = [`Location from ${ago(Math.max(0, fix))}`, `within ${Math.round(last.acc * 3.28084)} ft`, `battery ${last.bat}%`];
  if (last.spd > 1) facts.splice(1, 0, Math.round(last.spd * 2.23694) + ' mph');
  if (ended) show('Live view ended', 'This is the last known spot. Text the code again for a new link.');
  else if (quiet > 40) show('Phone not responding', `Last heard ${ago(quiet)}. It may be off or have no signal. ` + facts.slice(-1), 'late');
  else show(last.spd > 1 ? 'Live: moving' : 'Live', facts.join(' · '), 'on');
}
setInterval(tick, 1000);
map.on('dragstart', () => { follow = false; });
$('center').onclick = () => { follow = true; if (last) map.setView([last.lat, last.lon], Math.max(map.getZoom(), 16)); };

const bad = () => show('This link is incomplete', 'Open the full link from the text message, including everything after #.');
let tries = 0;
async function start() {
  try { key = await crypto.subtle.importKey('raw', bytes(location.hash.slice(1)), 'AES-GCM', false, ['decrypt']); } catch { return bad(); }
  connect();
}
function connect() {
  const es = new EventSource(`/api/${id}/events`);
  const queue = f => { chain = chain.then(f).catch(bad); };
  es.addEventListener('history', e => queue(async () => {
    const h = JSON.parse(e.data); tries = 0; skew = h.now - Date.now(); ended = h.ended;
    const seen = last ? last.sent : 0;
    for (const p of h.points) if (p.at > seen) place(await open(p), true);
    if (!last) show('Waiting for the phone', 'Connected. Its first location should show in a few seconds.');
    tick();
  }));
  es.addEventListener('point', e => queue(async () => { const p = JSON.parse(e.data); skew = p.now - Date.now(); ended = false; place(await open(p)); }));
  es.addEventListener('end', () => queue(() => { ended = true; tick(); }));
  es.onerror = () => {
    if (es.readyState !== 2) return; // the browser is already reconnecting
    if (!last) ++tries > 20 ? show('Nothing here', 'This link has expired, or the phone has no internet. Text the code again.')
      : show('Waiting for the phone', 'It has not connected to the internet yet. This page keeps trying.');
    setTimeout(connect, tries > 20 ? 15000 : 2000);
  };
}
start();
