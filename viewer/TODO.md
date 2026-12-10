# FTW Ring Viewer outcomes

## Mobile-first owner viewer — complete

The viewer provides a mobile-first responsive layout optimized for phone screens and touch interaction. It uses browser session storage for the Worker endpoint, device ID, and short-lived bearer token, with explicit sign-out and no persistent media storage.

## Device status — complete

The viewer shows device identity, activation state, token expiry, metadata count, latest metadata receipt, and clear loading, empty, expired-token, authentication-error, and network-error states.

## Event browsing — complete

The viewer shows synchronized events with offset pagination. Each event includes ID, timestamp, kind, duration, acknowledgment details, and media retention state. Event detail shows available media, upload timestamps, server retention expiry, and local-media state when reported by the backend.

## Authenticated media actions — complete

The viewer uses the current Worker media routes for authenticated encrypted video and thumbnail downloads. Download responses are held in memory only and object URLs are revoked. Expired or missing media is reported clearly.

## Explicit backend boundary

Protect and server-delete controls are not included because the current Worker does not expose those routes. Backend authentication and production hardening were intentionally left unchanged.
