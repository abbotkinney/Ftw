# BeachBoard mesh core

`src/mesh.rs` is the supplied transport-neutral relay core for message deduplication, TTL forwarding, store-and-forward, and `INV`/`REQ` gossip synchronization.

It is not yet a standalone Cargo crate because the supplied file depends on a sibling `crate::store::Store` implementation and a platform adapter. Keep it separate from the Kotlin FTW Ring camera and connect it later through explicit BLE, Meshtastic, MeshCore, or other transport adapters.

The mesh core must carry encrypted, authenticated envelopes. It must not be used to bypass Wi-Fi authorization, captive portals, radio rules, or device-owner consent.
