# Phone Guard live relay

Tiny Node server (no dependencies) that relays the phone's encrypted location to a map page.
Locations are encrypted on the phone with a key that lives only in the link after `#`, so the
server and its host never see where the phone is. Points are held in memory for a few hours.

- `GET /t/<id>#<key>` — the live map page
- `POST /api/<id>` — the phone posts an encrypted point (proves it with `X-Key`)
- `GET /api/<id>/events` — the map page's live stream

Run: `node server.js` (listens on `$PORT`, default 8080).
