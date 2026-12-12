# MR_SIAVASH_EL_AGENT phase audit — L0–L19

**Audit date:** 2026-12-10  
**Repository baseline:** `main` at `eb390be59c5e90a3f5cd68de7d7a32555f757a33`  
**Integration status:** Windows Hub task consumer remains merged from PR #49. PR #55 merged the L15 runtime-supervision slice, Android encrypted execution snapshots, and owner-confirmed Windows workspace/process operations. The exact PR head passed CI, Workflow Security Audit and Android build checks before merge. No live Hub Staging or physical-device acceptance is claimed.

## Assessment rules

- **Partial** means meaningful code and/or automated tests exist, but the phase's full scope, cross-platform contract, live integration, or acceptance evidence is incomplete.
- **Not implemented** means the repository has no end-to-end implementation for the named capability, even if adjacent infrastructure exists.
- A green CI job proves only the checks actually run by that workflow. It does not prove a clean end-user installation, a connected physical device, a live Hub deployment, or production readiness.
- The supplied phase list starts at L1 and does not define L0. L0 is therefore **undefined**, not guessed.

## Phase-by-phase status

| Phase | Status | Evidence already present | Missing work / acceptance |
|---|---|---|---|
| L0 — not specified | Undefined | No L0 title or scope was supplied with the phase table. | Product owner must define its title, deliverables, dependencies, and acceptance criteria before it can be audited. |
| L1 — Runtime Foundation | Partial | Windows FastAPI runtime, CLI, Tk desktop control center and service lifecycle; Android native app and WorkManager integration. | No single versioned cross-platform runtime contract, shared configuration model, unified lifecycle/diagnostics contract, or production install validation. |
| L2 — Device Identity & Registration | Partial | Stable local device identity; Hub pairing, rotating scoped credentials, Windows Credential Manager, Android Keystore-backed credentials. | No completed live Staging pairing/revocation/expiry round-trip or physical-device evidence on Windows and Android. |
| L3 — Task Runtime & State | Partial | Windows SQLite scheduler supports task creation, listing, cancellation, idempotency, missed deadlines and interrupted-task no-replay recovery. Android has a typed plan, sequential execution ledger, and encrypted execution snapshots; Hub tasks use leases and bounded completion records. | No shared durable task/result contract or common cancellation semantics. Android recovery still needs exact-head CI and physical process-death acceptance. |
| L4 — Windows Runtime | Partial | Fixed allowlisted app launches, explicit screenshot capture, loopback API, local scheduler, CLI/GUI, bounded workspace operations, and owner-confirmed process close requests for a fixed allowlist. Process close validates account/PID identity and posts `WM_CLOSE` only. | Broader Windows system adapters and general policy-bounded device operations are not implemented. Clean Windows 11 acceptance remains pending. |
| L5 — Android Runtime | Partial | Native companion, secure pairing, heartbeat, foreground voice, fixed app intents, owner-selected document access and reviewed plan actions. | Capability coverage is deliberately narrow; no broad adapter set, no background remote execution and no physical Android acceptance. |
| L6 — File & Document Operations | Partial | Windows screenshot capture; Android Storage Access Framework selection and local text preview with MIME, size and UTF-8 checks. | No general file-management workflow, safe file writes/moves, PDF extraction, document conversion, or tested cross-platform document contract. |
| L7 — Application Integration | Partial | Fixed Windows aliases and Android external intents; Android capability policy and confirmation gates. | No reusable application adapter registry, app discovery/installation lifecycle, or broad per-app integrations. |
| L8 — Browser & Web Integration | Partial | Windows opens a blank browser or fixed ChatGPT URL; Android validates HTTPS destinations before external intents. | No browser extension, controlled tab/session management, page-level automation adapter, or browser security/permission acceptance. |
| L9 — Local Tool Ecosystem | Partial | Compiled-in Windows actions and Android typed capability catalog/policy. | No dynamic local tool registry, signed skill/plugin packages, discovery/install/update lifecycle, compatibility checks, or tool sandbox. |
| L10 — Local Model Runtime | Partial | Windows local Ollama text provider; Android JNI llama.cpp runtime and optional imported GGUF models; local speech components exist. | No unified model lifecycle/resource manager, hardware-aware scheduling, standard model capability registry, model integrity/signature verification, or physical performance acceptance. |
| L11 — Offline & Edge Operations | Partial | Local Windows Vosk/TTS and Ollama path; Android on-device speech recognition and optional local Llama/Whisper runtimes. | No end-to-end offline acceptance matrix across supported devices, resource/battery budgets, or verified offline fallback for every advertised workflow. |
| L12 — Local Scheduling & Automation | Partial | Durable Windows SQLite scheduling, idempotent requests, cancellation, restart reconciliation and missed-deadline policy. Android WorkManager is used for heartbeat; planner execution is foreground and owner-reviewed. | No equivalent durable Android task scheduler, cross-platform recurrence semantics, or tested end-to-end schedule-to-action lifecycle on physical devices. |
| L13 — Device Data & Persistence | Partial | Windows SQLite task data; Windows credential vault; Android Keystore-backed credentials and encrypted execution snapshots. | No unified encrypted local data/migration/backup/export/retention contract; Android preferences and memory records are not yet part of a managed persistence model. |
| L14 — Remote Communication | Partial | HTTPS Hub pairing, credential rotation, redirect refusal, heartbeat; Android foreground task claims; Windows scoped task consumer on main. | Live Hub Staging round-trip, actual scope grant/revocation/expiry tests, device-to-Hub outcome reconciliation, and physical-device network acceptance are outstanding. |
| L15 — Monitoring & Recovery | Partial (merged in PR #55) | Windows scheduler startup recovery and no-replay policy; bounded Hub task outcomes; thread-safe runtime monitor and supervised scheduler/Hub heartbeat/Hub task workers with bounded exponential restart backoff; authenticated, sanitized /v1/runtime; Android encrypted plan snapshots, safe pending-state restoration, and UNKNOWN_OUTCOME conversion for dispatched or in-flight resource actions. | Exact-head CI and physical Windows/Android runtime acceptance remain open. No unified cross-platform event model or cross-device recovery acceptance. |
| L16 — Update & Runtime Lifecycle | Not implemented | Version fields and build workflows exist, but they are not a device update system. | Signed update metadata/artifacts, signature verification, staged rollout, rollback, migration compatibility, update health checks, and lifecycle manager. |
| L17 — Cross-device Coordination | Not implemented | Hub supports device registration/health and task relay primitives. | No Agent-side multi-device coordinator, device selection/capability matching, shared task ownership, conflict handling, or coordinated multi-device workflow. Hub primitives alone are not cross-device orchestration. |
| L18 — Hub & EL_AI Integration | Partial | Hub pairing/heartbeat is implemented; Android foreground task consumer is on main; Windows bounded consumer is merged on main (PR #49). | No shared-memory sync, no direct EL_AI adapter/contract, no live Hub Staging acceptance, and no verified ecosystem end-to-end workflow across HUB, EL_AI and EL_AGENT. |
| L19 — Device Testing & Production | Partial / not production-ready | The merged PR #55 head passed CI, Workflow Security Audit and Android debug-build/unit tests; main contains regression tests for Windows task transport, credential handling, PID identity, and graceful close requests. | Clean Windows 11 install, screenshots/app launch, microphone, Android physical-device tests, live provider API smoke tests, Hub Staging/revocation/expiry and production release evidence remain outstanding. |

## L15 monitoring and recovery increment

PR #55 merged `src/el_agent/runtime.py`, which supervises the Windows scheduler, Hub heartbeat, and Hub task-consumer workers. Unexpected exits trigger bounded exponential backoff; shutdown is coordinated through a stop event. The monitor stores only lifecycle state, restart count, timestamps, and exception class names. Authenticated `GET /v1/runtime` exposes these sanitized diagnostics. Regression tests cover worker restart after exception, restart after unexpected normal return, graceful stop, and the authentication boundary. The same PR adds Android execution snapshot serialization, AES-GCM persistence through `SecureStore`, process-death restoration, and fail-closed conversion of `DISPATCHED` / `WAITING_FOR_RESOURCE` steps to `UNKNOWN_OUTCOME`. Persistence is required before launching external activities or the document picker. The PR head passed CI, security audit and Android build checks. Physical-device runtime acceptance remains outstanding.

## Merged Windows Hub integration

The Windows Hub task consumer is merged on main in PR #49. It preserves API idempotency and scheduler error redaction, stores Windows Hub device credentials through Windows Credential Manager with validated migration/read-back verification, gates task polling on separately granted `app.launch` or `screen.capture` scopes, checks device/task identity and bounded leases, rejects oversized responses, and never replays ambiguous outcomes. Pairing remains heartbeat-only by default.

## Release gates that remain intentionally open

1. Use an isolated, owner-approved Hub Staging environment to verify pairing, action-scope grants, claims, completions, revocation, expiry, and audit.
2. Perform physical Windows 11 acceptance for clean installation, Credential Manager, workspace boundaries, graceful process closing, app launch, screenshot handling, and runtime restart/recovery.
3. Perform physical Android acceptance for pairing, foreground review, supported app intents, document picker, voice, offline model use, and process-death recovery.
4. Run live provider/API smoke tests with owner-supplied credentials and keep any required secrets in the provider's secret store, never in source.
5. Define L0 and its acceptance contract.
6. Design and implement the absent L16 signed update lifecycle and L17 cross-device coordinator as separately reviewed milestones.

No production deployment, live credential setup, actual device action, screenshot capture, or external publishing was performed in this repository audit.
