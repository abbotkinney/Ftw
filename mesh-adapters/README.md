# Mesh transport adapters

This directory contains transport-specific adapters kept separate from `mesh-core/` and the FTW Ring Android modules.

`lora-link/` was compared with the loose Rust sources in the `venice-bridge` repository and retained here as the Meshtastic, MeshCore, KISS/AX.25, and ham-radio adapter layer. It has no platform I/O; a future Android or other host binding must execute its actions through an explicit Bluetooth or serial adapter.

The adapter does not grant permission to use a radio network, bypass authentication, or bridge private encrypted traffic into amateur-radio paths. Review applicable radio rules and the adapter's own comments before deployment.
