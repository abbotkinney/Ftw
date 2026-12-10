# Documentation index

- [Phase 1 notes](phase1.md): camera data flow, limitations, hardening plan, and verification boundary.
- Root [README](../README.md): project scope, build commands, status matrix, and roadmap.
- Existing connectivity documentation in the root README and `docs/transport.md`, `docs/aware.md`, `docs/core.md`, and `docs/testing.md` applies to the isolated later-phase Module 7 library only.
- [Enrollment and metadata protocol](enrollment-protocol.md): public-key identity and HTTPS metadata contract.
- [Backend service](../backend/README.md): tested SQLite/FastAPI enrollment, owner activation/revocation, short-lived bearer tokens, signature verification, and idempotent metadata receipt. Android token provisioning is the next increment.
- [Cloudflare D1 backend](../backend-cloudflare/README.md): deployable TypeScript Worker and D1 migration preserving the enrollment and metadata API.
