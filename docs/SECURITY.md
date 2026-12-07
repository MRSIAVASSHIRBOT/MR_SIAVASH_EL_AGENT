# Security model

The companion's local API is bound to 127.0.0.1 only and has no inbound remote-control transport. The optional desktop control center starts the same API on loopback in-process when it is not already running. A cryptographically random local bearer token is stored outside the repository.

Allowed operations are explicit screenshot capture, launching a fixed application alias (Notepad, Calculator, Explorer, the system browser on a blank page, or the fixed official ChatGPT URL), scheduling one of those launches up to 30 days ahead, listing tasks, and cancelling pending tasks. The desktop control center accepts only a small deterministic Persian/English command grammar that maps to those same fixed operations; unknown requests are rejected without execution.

Arbitrary shell or script execution, caller-supplied executable paths and URLs, keystroke logging, hidden capture, microphone recording, credential collection, unrestricted file access, unattended messaging/publishing/purchases, and non-loopback network exposure are excluded.

The authenticated fixed-script catalogue exposes only Python runtime metadata and two fixed PowerShell diagnostics (engine version and Windows OS summary). It accepts script IDs only, never source text or caller-supplied arguments, invokes processes without a shell, disables profiles, uses a six-second timeout and caps output at 4 KB. It is not a general-purpose script runner.

The authenticated workspace API is confined to the dedicated Documents/MR_SIAVASH_EL_AGENT directory. It supports UTF-8 text files only, rejects traversal and symlinks, bounds each file to 1 MB, and requires an explicit owner-confirmed flag for writes and deletes. The process inventory is bounded and returns only PID, display name and resident-memory use. Process termination is restricted to Notepad, Calculator and Paint process names, verifies the PID/name pair immediately before action, requests graceful termination only, and requires explicit owner confirmation. No arbitrary PID termination or force-kill fallback exists. These endpoints are local API capabilities; a Telegram client must separately implement owner-only two-step confirmation before invoking any mutating endpoint.

Run as the normal desktop user, not elevated administrator. Keep the token private. Screenshot files remain local under the application data directory. Do not expose the token to browser JavaScript. Optional Hub pairing uses a five-minute owner-created one-time challenge, short-lived device access credentials, rotating refresh credentials, owner-side revocation, and a heartbeat scope only. The companion sends only device ID, agent version, runtime state, and uptime to the configured Hub. It never forwards the local API token. HTTP Hub URLs are accepted only for localhost; external Hub origins must use HTTPS. On Windows, Hub device credentials are stored in Windows Credential Manager; a legacy file is removed only after validated migration and verified vault read-back. Non-Windows development uses the private local credential file adapter. On main, the Windows Python Hub client is heartbeat-only. Android's manual foreground-only app.launch consumer is merged on main. This review branch keeps pairing heartbeat-only by default and adds a Windows task consumer that does not poll until `app.launch` or `screen.capture` is separately granted; screenshot execution additionally requires an owner-confirmed task. Android claims tasks manually in the foreground and asks for a separate on-device approval. Both paths enforce task/device/scope identity, bounded leases, strict completion responses, and no automatic replay after ambiguous outcomes. Live Hub Staging, revocation/expiry, and physical-device acceptance remain release gates. Shared-memory synchronization is not enabled.


## Text provider boundary

- Local inference is the default and targets only the loopback Ollama endpoint.
- Online and hybrid inference require explicit mode selection; cloud credentials are stored only in a supported OS credential store.
- The online adapter uses a fixed HTTPS endpoint, refuses redirects, bounds request/response sizes, and does not expose keys in logs or error messages.
- Model output is display-only. It is never passed to a shell, script runner, application launcher, or device-action executor.
- Microphone audio, screenshots, files, Hub memory, and device telemetry are not included in text-provider requests.


## Android planner and local-model boundary

- The Android planner sends only the user-entered text after an explicit button press. Files, microphone audio, screenshots, Hub credentials, and local memory are excluded.
- Online planning uses a fixed zero-cost-first provider chain: Gemini API Free tier (`gemini-4-hydrogen`) followed by OpenRouter's `openrouter/free` router. Only keys saved by the owner in the Android Keystore-encrypted local payload are used. No paid-provider fallback, automatic upgrade, or credit purchase exists. The Google API project must remain on the Free tier with billing disabled; the app cannot inspect external billing settings. Free-tier data-use and quotas vary by provider; do not submit sensitive information.
- Redirects are refused, request/response sizes are bounded, transient quota/rate-limit failures are distinguished, and each configured provider is attempted at most once per planning request.
- Planner output is parsed into a typed proposal and independently checked for allowed operations, fixed app aliases, HTTPS navigation, step identity, dependencies, and size limits. It is never interpreted as shell, script, or arbitrary executable code.
- Every step requires a separate owner confirmation. Document steps use Android's system picker and require a read URI grant before bounded local preview. External intents remain pending until the owner returns and acknowledges the outcome; failed or interrupted sessions are not replayed.
- Optional offline Whisper/GGUF model files are imported into app-private storage with size and container-magic validation. These checks do not establish cryptographic authenticity; only trusted model files should be used.

## Android voice and Hub task boundary

- Voice capture is push-to-talk, foreground-only, and on-device. The app requests microphone permission at runtime, bounds each capture, and stops listening when the activity leaves the foreground. No always-on wake word or cloud speech fallback is enabled.
- A call phrase opens a confirmation dialog. The owner must tap **تماس** and grant Android's `CALL_PHONE` runtime permission before a call to the previously selected contact can start.
- Hub task claiming is manual and foreground-only. Only the exact owner-paired device and `app.launch` scope are accepted; only fixed ChatGPT/browser aliases are launchable. Each task requires a separate approve/reject dialog. Remote screenshots, arbitrary packages/URLs, shell commands, and background UI launches are excluded.
- The client checks task lease and execution deadlines before reporting outcomes. Late or ambiguous results are withheld and never replayed; Hub reconciliation records an unknown outcome. A timeout is not a hard cancellation mechanism for an Android intent.
- Live Hub Staging, physical-device acceptance, and revocation/expiry testing remain release gates.


## Worker supervision and recovery

The runtime supervisor manages only the configured scheduler, Hub heartbeat, and explicitly enabled Hub task consumer. Unexpected worker exits use bounded exponential backoff; normal shutdown signals workers and waits for blocking work to finish. Authenticated `GET /v1/runtime` exposes worker state, restart counts, timestamps and exception class names only. Exception messages, local bearer tokens, Hub credentials, environment variables, process command lines, and file contents are not returned.

Android execution snapshots use the existing Keystore-backed AES-GCM store. A process restart restores only safe pending review state; actions already dispatched or waiting for an external resource become `UNKNOWN_OUTCOME` and are never automatically replayed. A supervisor restart is not evidence that an external action succeeded.


## Explicit system metrics

System diagnostics are collected only after an authenticated owner request. The snapshot is one-shot and contains bounded OS, aggregate CPU/memory, system-volume capacity, aggregate network-byte counters, and uptime fields. It intentionally excludes hostname, IP/MAC addresses, process command lines, clipboard, keyboard, camera, microphone, and file content. No background metrics job, telemetry upload, or public endpoint is enabled.
