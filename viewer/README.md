# FTW Ring Viewer

FTW Ring Viewer is a mobile-first owner console for the existing Cloudflare Worker. It uses the device’s short-lived bearer token and does not add a new backend or account system.

## What it provides

The viewer accepts an HTTPS Worker endpoint, device ID, and short-lived bearer token. Those values are held in browser `sessionStorage` only and are removed by **Sign out** or when the browser session ends. The UI shows device state, token expiry, metadata receipt count, latest receipt time, paginated synchronized events, event details, media retention dates, and encrypted video/thumbnail download actions.

Media is never persisted by the viewer. A download is held as an in-memory browser object URL long enough to start the save, then the object URL is revoked. The downloaded `.ftwclip` files remain encrypted FTW envelopes; this browser does not decrypt or play them.

The viewer intentionally does not show protect or server-delete controls because the current Worker has no corresponding routes. Server expiry remains controlled by the existing Worker retention policy, and local deletion remains controlled by the Android policy.

## Development

```bash
npm install
npm run check
npm run dev -- --host 0.0.0.0 --port 3000 --strictPort
```

The app is a static Vite build:

```bash
npm run build
```

## Deploy to Vercel for testing

The repository includes `vercel.json` for a static Vite deployment. Vercel hosts only this viewer; the Cloudflare Worker remains the authenticated API and continues to own D1 metadata, R2 media, token validation, and retention.

Before deploying, redeploy the Worker with the viewer routes and CORS support:

```bash
cd ../ftw-ring/backend-cloudflare
npm run check
npx wrangler d1 migrations apply ftw-ring-events --remote
npx wrangler deploy
```

Then choose either deployment method:

### Vercel Dashboard with Git

1. Put this viewer project in a GitHub repository, or connect the repository that contains it to Vercel.
2. In Vercel, choose **New Project**, import the repository, and set the project root to the viewer directory if the repository contains multiple projects.
3. Keep the detected Vite framework settings. The committed configuration uses `npm ci`, `npm run build`, and `dist`.
4. Deploy a Preview first and open its generated URL on the phone.
5. Keep the Preview URL for the month-long test, or promote a verified deployment to a Vercel production URL.

### Vercel CLI from a computer terminal

```bash
cd ftwviewer
npm ci
npm run check
npm run build
npx vercel login
npx vercel
npx vercel --prod
```

The first `vercel` command creates a Preview deployment and asks which Vercel project to use. The `--prod` command creates the production deployment after the Preview build succeeds. Do not put the Worker bearer token or any Cloudflare secret in Vercel environment variables; the viewer asks for a short-lived token at runtime and keeps it in browser session storage only.

For a personal, non-commercial test, the Vercel Hobby plan is sufficient, but Vercel may change or remove Hobby deployments. Delete the Vercel project after the test month if it is no longer needed.

The Worker must be deployed with the bearer-authenticated viewer routes before the viewer can load status and events:

```text
GET /v1/devices/{device_id}/status
GET /v1/devices/{device_id}/events?offset=0&limit=20
GET /v1/devices/{device_id}/events/{event_id}
GET /v1/devices/{device_id}/events/{event_id}/media/video
GET /v1/devices/{device_id}/events/{event_id}/media/thumbnail
```

No video bytes are sent to the viewer until the owner presses a download button. The current Worker still controls authentication, R2 retention, and media expiry.
