# FTW Ring and Venice Bridge

This repository is the central development workspace for the BeachBoard/Venice Bridge envelope.

## Modules

- `android-camera/` — FTW Ring offline-first Android security camera.
- `core/` — shared Kotlin connectivity contracts, packet crypto, priority scheduling, and opaque relay custody.
- `android/` — Android connectivity library, including the optional Wi-Fi Aware controller.
- `backend-cloudflare/` — Cloudflare Worker, D1 migrations, and private R2 media routes.
- `viewer/` — mobile FTW Ring owner viewer for Vercel or another static host.
- `mesh-core/` — Rust mesh relay source supplied for the BeachBoard messaging layer.
- `backend/` — earlier local backend foundation retained for reference and development.
- `docs/` — architecture, protocol, testing, and deployment notes.
- `.devcontainer/` — GitHub Codespaces and VS Code Dev Container configuration.
- `infra/docker/` — local development container and Compose configuration.
- `.github/workflows/` — reproducible CI checks.

The Android camera, shared connectivity library, Wi-Fi Aware transport, Cloudflare backend, viewer, and mesh source are separate modules. Do not flatten them into one application or treat a local peer link as internet access.

## Quick start

```bash
./scripts/bootstrap.sh
./gradlew :core:test :android:testDebugUnitTest :android-camera:testDebugUnitTest
cd viewer && npm run check && npm run build
cd ../backend-cloudflare && npm run check
```

Build the debug APK with:

```bash
./gradlew :android-camera:assembleDebug
```

The APK output is under `android-camera/build/outputs/apk/debug/` and is intentionally ignored by Git.

## Local services

Run the static viewer:

```bash
cd viewer
npm ci
npm run dev -- --host 0.0.0.0 --port 3000 --strictPort
```

Run the Cloudflare Worker locally:

```bash
cd backend-cloudflare
npm ci
npm run db:local
npm run dev
```

The Worker still needs Cloudflare account deployment for remote D1 and R2 testing. Do not commit `.dev.vars`, tokens, private keys, Android signing files, or local credentials.

## GitHub Codespaces and IDEs

Open this repository in GitHub Codespaces or VS Code Dev Containers. The configuration installs Java 17, Node.js 22, Rust, and Android SDK support. Run the same Gradle, npm, and Worker commands inside the environment.

The `.vscode/` directory contains recommended extensions and tasks. Android Studio can open this repository directly using the root `settings.gradle.kts`.

## Docker

The Compose file starts the viewer and can optionally start the local Worker:

```bash
docker compose up viewer
docker compose --profile backend up
```

Docker is a development option. It does not replace Android Studio or an Android device for camera and Wi-Fi Aware hardware testing.

## Delivery boundaries

HTTPS remains the validated-authorized-internet path. Wi-Fi Aware is a local authenticated peer and custody transport. BLE, Meshtastic, MeshCore, WebRTC, and other transports must use explicit adapters and authorization records before they are enabled.

FTW Ring works offline for camera capture, motion detection, encrypted local recording, metadata, and playback. Server synchronization and remote viewing require the configured backend and authorized connectivity.
