# FTW Ring — Oracle Map Integration Specification

## Goal
Add an Oracle Map / Network view to the existing FTW Ring owner experience without replacing
camera capture, event history, encrypted media, or the existing Worker-backed viewer.

## UI responsibilities
- Render Oracle GeoJSON with layer filters: AREDN nodes, Venice Bridge gateways, services,
  community sites, and planned locations.
- Pin detail shows source, status, observed_at, verified_at, confidence, notes, and visibility.
- Distinguish reported/unverified pins from adapter-observed or independently verified pins.
- Display links only when a real link observation exists; style RF, DTD, and tunnel distinctly.
- Display freshness labels; stale records remain visible but visibly stale.
- Owner/editor mode: add pin, drag pin, edit metadata, retire pin, and export patch.
- Read-only community view omits operator/private records and sensitive location data.

## API contract
Read:
- GET /api/oracle/v1/map/network.geojson
- GET /api/oracle/v1/records/{id}
- GET /api/oracle/v1/changes?since=...

Write (owner/editor only, revision checked):
- POST /api/oracle/v1/records
- PATCH /api/oracle/v1/records/{id}
- POST /api/oracle/v1/observations

These are proposed Oracle endpoints, not claims about existing deployed APIs.

## Security
- Browser must never receive an Oracle admin/service token.
- Use an authenticated owner session or same-origin backend proxy.
- Enforce visibility server-side; hiding a pin in JavaScript is not access control.
- Record every map edit in audit history.
- Require confirmation before publishing precise private infrastructure locations.

## Integration rule
Inspect the current FTW Ring repository, routing, and authentication before coding. The existing
FTW Ring viewer is a camera event/media experience backed by Cloudflare Worker/D1/R2. Add an
isolated map module or route; do not replace its backend or camera workflow.
