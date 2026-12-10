# Venice Bridge comparison

The `abbotkinney/venice-bridge` repository was inspected without modifying it. Its loose Kotlin and documentation files describe the same FTW connectivity subsystem that is now organized under `core/`, `android/`, and `docs/` in this repository.

The repository also contains a Rust `lora_link` module. Its source was copied without code changes to `mesh-adapters/lora-link/`, where it remains separate from the transport-independent `mesh-core/` relay source and from the Android camera modules.

The loose duplicate Kotlin files, generated logs, static upload page, and prebuilt AAR/JAR copies from `venice-bridge` were not copied to the repository root. The supplied ZIP and the Android debug APK are preserved under `artifacts/`, with SHA-256 checksums in `artifacts/SHA256SUMS`.

The existing `docs/HANDOFF_FOR_AI_CLIENTS.md` and `docs/INTEGRATION_SPEC.md` files from the target `Ftw` repository were preserved. The `venice-bridge` repository was not changed, committed to, or pushed to.
