# Phase 1 implementation notes

## Data flow

CameraX `Preview` and `ImageAnalysis` are bound to the visible activity. `MotionEngine` samples the Y plane locally and closes every `ImageProxy`, so no image leaves the process. A motion decision starts CameraX `VideoCapture` into an app-cache temporary MP4. After finalization, `EncryptedClipStore` writes a Keystore-backed AES-GCM file under `files/ftw-ring/events`; only then is a Room `CameraEvent` inserted. The temporary plaintext is deleted after successful encryption. The gallery reads Room metadata, decrypts one selected clip into cache, and launches a local media viewer through a non-exported `FileProvider` grant.

## Constraints

Android may pause or kill an activity, throttle camera work, revoke permissions, or suspend background execution. The first increment therefore keeps camera ownership visible and does not claim unattended boot recording. The app requires CameraX-compatible camera hardware and available storage. Keystore behavior, codec support, thermal limits, and third-party playback vary by device. The current post-roll is 30 seconds and there is no encoded pre-roll buffer.

## Planned hardening

- Replace activity-owned capture with a reviewed foreground recording service and explicit owner policy.
- Add an encoded segmented ring buffer for true pre-roll.
- Generate a thumbnail from a captured frame and store its encrypted path.
- Make retention delete expired event rows and their clip files atomically enough for crash recovery; expose storage quota to the owner.
- Add process-death/reboot reconciliation for orphaned temporary and encrypted files.
- Add instrumentation tests on at least two Android API levels and real devices.
- Add thermal, low-light, orientation, codec, long-run battery, and disk-full tests.

## Honest verification status

The repository contains source implementation and test plans. A generated APK, physical-device camera test, reboot test, and lint-clean result must only be reported after those commands/tests actually complete. The prior connectivity module's archived test results do not prove Phase 1 camera behavior.
