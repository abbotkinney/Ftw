# VENICE PROJECT — MASTER CONTEXT FOR AI CLIENTS

Version 0.1.0 · 2026-12-04 · Handoff snapshot

## Mission
Build a local-first community communications and creative ecosystem around Venice Beach:
Venice Tag for community identity/discovery/local music; Venice Bridge for local network
infrastructure and services; Venice Voice for audio calling; FTW Ring for the FTW application
and owner-facing tools; Venice Oracle for shared, versioned project information and coordination.

## Names and boundaries
- **Venice Oracle:** shared source of truth, provenance, change history, project registry, network
  inventory, and machine-readable exports/API.
- **Venice Bridge:** network/service infrastructure and local gateway. Local functions should
  continue if the VPS or internet is unavailable.
- **Venice Tag:** community-facing experience, local music and connecting people.
- **Venice Voice:** audio calling layer; P2P-first media with TURN fallback is a target, not a
  claim of deployment.
- **FTW Ring:** the FTW application and owner-facing tools. Preserve existing camera/security
  functionality; do not conflate it with Venice Tag or rewrite it casually.
- **Adapters:** integrations to distinct transports and external systems. They do not own identity,
  membership, trust, or application semantics.

## Architecture direction
1. Local-first: local Bridge services remain useful without Oracle/VPS connectivity.
2. Oracle provides central coordination, canonical records, identity/registry services, history,
   and cross-client context; it is not the sole runtime dependency for local communications.
3. Local gateways cache configuration and queue permitted telemetry for later synchronization.
4. Wi-Fi/Ethernet, AREDN, Meshtastic, MeshCore, and internet/VPN are distinct transports. Do not
   collapse their security or regulatory boundaries.
5. Applications sit above transports.
6. FTW Ring can present owner-facing status and map views; canonical data belongs in the Oracle
   record store, not UI code or an agent's memory.

## Honest status rules
- Inspect the actual private repository and current branch before implementation.
- Never assume a generated ZIP is merged.
- Do not claim code was merged, built, tested, or deployed unless the operation occurred.
- Separate completed, tested, proposed, blocked, and not deployed.
- Preserve conflicting observations; do not silently choose one.
- Never expose secrets in logs, commits, AI context exports, screenshots, or map popups.

## Safety and deployment constraints
- Do not deploy, change DNS, open firewall ports, modify VPNs, or alter live radio/router settings
  without explicit authorization.
- Keep local Venice networking functional if Oracle is unavailable.
- No secret keys, passwords, enrollment tokens, bearer tokens, or private user data in project
  context files.
- AREDN is amateur-radio infrastructure. Do not route encrypted/obscured content over amateur
  RF in violation of applicable rules. Keep private Venice Voice/identity traffic off AREDN RF.
- Do not infer direct RF links from a node appearing on a map or mesh host list.

## Agent workflow
1. Read this handoff and the relevant module specification.
2. Inspect the actual repository, branch, and current implementation.
3. Make scoped source-code changes when requested; do not let Oracle record governance block normal
   code edits.
4. List exact files changed and tests actually run.
5. Preserve existing behavior unless a change is explicitly authorized.
6. Record project decisions and canonical Oracle data through their designated review process.
