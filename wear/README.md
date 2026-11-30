# `:wear` — Wear OS Application Module (Phase B Target)

This Gradle module is prepared in Phase A so the multi-module project builds with matching package identity:

- `applicationId`: `com.flowbridge.companion` (intentionally identical to `:mobile` for Wear OS Data Layer `MessageClient` / `DataClient` compatibility; both APKs must also be signed with the same certificate).
- `namespace`: `com.flowbridge.companion.wear`
- Watch UI, audio recording, and Data Layer transport are **NOT IMPLEMENTED** in Phase A and will be built in **Phase B**.
