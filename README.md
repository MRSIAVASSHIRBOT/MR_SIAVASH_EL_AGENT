# MR_SIAVASH_EL_AGENT

**Personal Digital Operator — Windows desktop + Android companion preview**

**Operational capabilities:** [AWI, GPI, CGI, PAIOS, gap detection, planning, self-evaluation, quality and security requirements](docs/OPERATIONAL_CAPABILITIES.md).

A device-side companion for the MR_SIAVASH ecosystem. Windows provides the local API, CLI, desktop control center and local scheduler. The bounded outbound Windows Hub task consumer is merged into main (PR #49). Pairing is heartbeat-only by default; polling starts only after the owner separately grants `app.launch` or `screen.capture`, and screenshot tasks require task-level owner confirmation. The L15 runtime-supervision slice and owner-confirmed Windows workspace/process operations are merged in PR #55. They passed the PR's exact-head CI, security and Android build checks; physical Windows acceptance remains pending. The Android companion retains owner-initiated Hub pairing, encrypted credentials, periodic heartbeat, a locally validated AI planner, optional offline models, and a merged foreground-only owner-approved Hub `app.launch` consumer. Live Hub Staging and physical-device acceptance remain pending.

> **Canonical portfolio alignment (2026-11-27):** EL_AGENT is a first-class product in the four-product ecosystem, with independent local/device execution ownership for Windows and Android. HUB integration is optional and must not be required for core local operation. See [ADR-0051](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_HUB_AI/blob/main/docs/architecture/decisions/ADR-0051-four-product-ecosystem-scope-and-telegram-ownership.md), [G0–G12 governance](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_HUB_AI/blob/main/docs/GOVERNANCE_PRODUCT_STRATEGY_G0_G12.md), [D0–D14 phase gates](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_HUB_AI/blob/main/docs/roadmap/FOUR_PRODUCT_TECHNICAL_PHASES.md), [requirements](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_HUB_AI/blob/main/docs/requirements/ECOSYSTEM_REQUIREMENTS.md), and [ownership RACI](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_HUB_AI/blob/main/docs/governance/OWNERSHIP_RACI.md).


## What works in this MVP

- Local API bound to 127.0.0.1 only; no LAN or public listener.
- Random local bearer token and authenticated control endpoints.
- Explicit screenshot capture saved locally.
- Launch Notepad, Calculator, Explorer, the default browser on a blank page, or ChatGPT at its fixed official URL.
- Schedule one of those app launches up to 30 days ahead.
- List and cancel pending scheduled tasks.
- Read and list UTF-8 files inside the dedicated Documents/MR_SIAVASH_EL_AGENT workspace; write and delete require explicit owner confirmation. Paths cannot escape the workspace, symlinks are rejected, and text payloads are limited to 1 MB.
- List a bounded process inventory for the current Windows user only, without command lines or executable paths; gracefully stop only a small fixed allowlist of that user's applications after explicit owner confirmation. The API rechecks account ownership before stopping a process.
- Desktop control center with task listing/cancellation and ISO-8601 scheduling.
- A deterministic Persian/English command parser for a small allowlist (e.g. «اسکرین‌شات بگیر» and «برو داخل چت جی پی تی»); unknown commands are rejected.
- CLI commands so everyday use does not require Swagger or custom scripts.

MR_SIAVASH_HUB_AI is the authority for device identity, scoped credentials, registry, revocation, task policy, and device health. The merged Windows task consumer polls only after the owner separately grants the exact executable action scope; heartbeat-only pairing never polls. `app.launch` is restricted to fixed aliases, while `screen.capture` additionally requires task-level owner confirmation. Android continues to claim tasks manually in the foreground and requires on-device approval. Live Staging, revocation/expiry, and physical-device acceptance remain release gates. Shared memory synchronization is not enabled. The workspace/process operations merged in PR #55 remain local and owner-confirmed; process closing sends `WM_CLOSE` to validated visible windows and never falls back to force termination.

The local API exposes these owner-confirmed operations to trusted clients. The Telegram integration remains separately gated and must present an explicit confirmation step before file writes/deletes or process termination. No arbitrary PowerShell/Python payload is accepted; no remote input injection, clipboard collection, camera or microphone capture is provided by this feature set.

## Requirements

- Windows 11 recommended (Windows 10 may also work)
- Python 3.11+
- A signed-in desktop session for screenshots and interactive app launches

## Install

### Install from the verified Windows CI bundle

1. Download and extract the `mr-siavash-el-agent-windows-install.zip` artifact.
2. Inside it, extract `MR_SIAVASH_EL_AGENT-Windows-Source.zip` into a folder.
3. Open PowerShell in that extracted source folder and run:

       Set-ExecutionPolicy -Scope Process Bypass
       .\\install.ps1

The bundle also includes the built `.whl` package. The supported first-run path above uses the source installer so it can create the virtual environment, install dependencies, initialize the local token, and create the desktop shortcut.

Open PowerShell in the downloaded/cloned repository directory:

    Set-ExecutionPolicy -Scope Process Bypass
    .\install.ps1

The installer creates a virtual environment, installs the app, creates a local API token, and places a desktop shortcut that opens the control center. The token is printed once; keep it private.

If you prefer manual installation:

    py -3.11 -m venv .venv
    .\.venv\Scripts\Activate.ps1
    python -m pip install --upgrade pip
    python -m pip install -e .
    python -m el_agent setup

## Run

Start the desktop control center (it starts the local API automatically if needed):

    .\.venv\Scripts\el-agent.exe gui

Or run the API separately without the GUI:

    .\.venv\Scripts\el-agent.exe serve

In another PowerShell window, run commands from the repository directory:

    .\.venv\Scripts\el-agent.exe status
    .\.venv\Scripts\el-agent.exe screenshot
    .\.venv\Scripts\el-agent.exe launch notepad
    .\.venv\Scripts\el-agent.exe launch calculator
    .\.venv\Scripts\el-agent.exe launch chatgpt
    .\.venv\Scripts\el-agent.exe tasks

Schedule an app launch using an ISO 8601 time that includes its UTC offset. Example:

    .\.venv\Scripts\el-agent.exe schedule chatgpt --at "2026-11-21T14:00:00+04:00"

Cancel a pending task:

    .\.venv\Scripts\el-agent.exe cancel TASK_ID

### Scheduler recovery policy

- Pending tasks execute when due, including after a short device restart/offline window.
- A task more than 24 hours overdue is marked `missed` and is not launched unexpectedly.
- A task left in `running` after a process restart is marked `unknown_outcome`; it is never replayed because the previous launch may already have taken effect.
- Use `el-agent tasks` to inspect the final status. Unknown outcomes require owner review; the scheduler will not guess or retry.

## Text intelligence (Windows)

The Windows agent provides explicit `local`, `online`, and `hybrid` text-chat modes. Local is the default and uses Ollama at `127.0.0.1:11434`; online and hybrid require a separately configured API key and model ID.

```powershell
# Local only; no prompt is sent to a cloud provider
el-agent chat --mode local "سلام، خودت را معرفی کن"

# Optional cloud API; configure the model ID and OS-stored key first
$env:EL_AGENT_CLOUD_MODEL = "YOUR_ENABLED_API_MODEL_ID"
el-agent provider-key set
el-agent chat --mode online "Explain hybrid AI"

# Cloud-first with local Ollama fallback
el-agent chat --mode hybrid "Compare local and cloud inference"
el-agent ai-status
```

Online API usage may incur separate charges. Model output is plain text only and cannot execute tools, shell commands, or device actions. See [docs/PROVIDER_SETUP.md](docs/PROVIDER_SETUP.md).

## Voice assistant (Windows push-to-talk)

The first voice release is opt-in and local-only. It does not keep the microphone open, detect the wake word, or upload audio.

See [docs/VOICE_SETUP.md](docs/VOICE_SETUP.md) for installation of optional audio packages and a Persian Vosk model. After setup, open the desktop GUI and use the Push-to-Talk panel. Only the existing fixed app-launch and explicit screenshot commands can execute; unsupported speech is rejected.

Quick setup check:

    el-agent voice-check

The wake word «سیا» and optional cloud reasoning remain later phases.

## Pair with MR_SIAVASH_HUB_AI (least-privilege device scopes)

The Hub API must be deployed and reachable over HTTPS (HTTP is accepted only for localhost). Pairing is owner-initiated and the one-time code expires after five minutes.

1. Get this installation's stable device ID and least-privilege pairing payload:

       .\.venv\Scripts\el-agent.exe device-id

2. In the same PowerShell session, set your Hub owner access token (do not commit it or paste it into source files):

       $env:MRHUB_OWNER_TOKEN = "PASTE_OWNER_ACCESS_TOKEN"

3. Create an owner-authorized pairing challenge. Replace the Hub origin and use the device ID printed in step 1:

       $HubUrl = "https://YOUR-HUB-ORIGIN"
       $Payload = @{
         device_id = "PASTE_DEVICE_ID"
         platform = "windows"
         label = "Windows personal assistant"
         advertised_capabilities = @("device.heartbeat")
         # Pairing starts with heartbeat only. The merged Windows consumer polls only
         # after the owner separately grants app.launch or screen.capture.
         scopes = @("device.heartbeat")
       } | ConvertTo-Json
       $Challenge = Invoke-RestMethod -Uri "$HubUrl/devices/pairing-challenges" -Method Post -Headers @{ Authorization = "Bearer $env:MRHUB_OWNER_TOKEN" } -ContentType "application/json" -Body $Payload

4. Pair locally. The command prompts for the short-lived code without echoing it:

       .\.venv\Scripts\el-agent.exe pair --hub-url $HubUrl

5. Check pairing and granted scope:

       .\.venv\Scripts\el-agent.exe hub-status

Once paired, the Windows client sends minimal heartbeat metadata by default. Windows task polling remains disabled until the owner separately grants `app.launch` or `screen.capture`; each screenshot task still requires owner confirmation. The bounded Windows consumer is merged in [PR #49](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_EL_AGENT/pull/49). Android's consumer is implemented and merged in [PR #25](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_EL_AGENT/pull/25): it claims tasks only after an explicit foreground tap and requires an on-device approve/reject dialog. Android accepts only ChatGPT/browser aliases and never accepts remote screenshots or background launches. Both consumers still require a deployed Hub API, live Staging round-trip, and physical-device acceptance.

To disconnect, run el-agent unpair to remove local credentials, then revoke the device from the Hub owner device registry using DELETE /devices/{device_id}. Local unpairing alone does not revoke the Hub-side device record. If you later need to pair this installation again after revocation, run el-agent reset-device-id and type RESET; this creates a new device identity without changing any existing Hub audit history.

Optional: start the local Agent automatically after this Windows user signs in (no administrator elevation required):

    .\\install-startup.ps1

Remove that startup task at any time with:

    .\\uninstall-startup.ps1

This startup option runs the loopback-only API in the background; it does not enable remote access. The API documentation is available locally at http://127.0.0.1:8765/docs.

## Runtime diagnostics

The local runtime supervises its scheduler, Hub heartbeat, and Hub task-consumer workers. Unexpected worker exits are restarted with bounded exponential backoff; normal application shutdown stops workers cleanly. Authenticated diagnostics are available at `GET /v1/runtime` using the local bearer token. The response contains only worker state, restart counts, timestamps, and exception class names; exception messages and credentials are never returned. A supervisor restart never replays a Hub action or external Android intent whose outcome may be unknown; those operations remain marked `UNKNOWN_OUTCOME` until an explicit owner review.

```powershell
$Token = Get-Content "$env:LOCALAPPDATA\\MR_SIAVASH_EL_AGENT\\api.token" -Raw
Invoke-RestMethod -Uri "http://127.0.0.1:8765/v1/runtime" -Headers @{ Authorization = "Bearer $Token" }
```

## Read-only system diagnostics

The owner can explicitly request a one-shot system snapshot with `el-agent system-status` or the authenticated loopback endpoint `GET /v1/system/status`. It reports OS family/release/architecture, logical CPU count and aggregate usage, RAM totals, system-volume capacity, aggregate network byte counters, and uptime. It does not collect hostnames, IP/MAC addresses, process command lines, clipboard, keyboard, camera or microphone data. No background telemetry or automatic upload is enabled.

## Security boundaries

- The local API is loopback-only; no inbound remote-control transport is exposed. The merged Windows Hub consumer is outbound-only, owner-scoped, capability-limited, heartbeat-only by default, and polls only after a separate action-scope grant; screenshot tasks require owner confirmation. The workspace/process endpoints merged in PR #55 remain local and owner-confirmed. Process closing uses a graceful `WM_CLOSE` request after account/PID identity checks and has no force-kill fallback. Android's task consumer is outbound-only, foreground-only, and gated on explicit on-device approval, Hub deployment and physical-device acceptance.
- Every control endpoint requires bearer authentication.
- Screenshot capture is explicit and files remain on the local device.
- Application launch is restricted to fixed aliases; no arbitrary shell, script, executable path, arguments, or caller-supplied URL is executed.
- Scheduled actions are limited to the same allowlist and are visible/cancellable.
- No keystroke logging, hidden monitoring, credential extraction, unrestricted file access, or unattended external messages/publishing.
- Run as the normal desktop user, not elevated administrator.

## Android companion preview (0.9.0)

The native Android project is in `android/`. Preview 0.9.0 refreshes the home screen and multi-accent visual system, groups device tools by task, adds quick actions, and uses spoken-name contact lookup without a saved quick-contact shortcut. It retains Android Keystore credential storage, owner-initiated Hub pairing, HTTPS-only Hub communication, a WorkManager heartbeat, and foreground-only owner-approved Hub app-launch tasks.

### Offline voice

- Whisper Tiny is bundled for local speech-to-text. Voice capture starts only after the user presses the microphone button; there is no always-on wake-word listener.
- Tiny-Ava v2 is bundled for Persian and English text-to-speech. Persian voices **Parisa** and **Mana** are selectable. Speech is enabled by default and runs locally through ONNX Runtime; Android's system Persian TTS voice is not required.
- Speech settings include enable/disable, speed, volume, pause, resume, and stop. The model is loaded on first speech use to reduce startup memory use.
- Voice model files are pinned to an upstream source commit and their Git blob hashes are checked during the Android build. Model and code attributions are included in the APK and shown in Settings.
- Spoken contact names are searched locally. If multiple contacts match, the user must choose the intended result. Android's contact and phone permissions remain under the user's control.

### AI and reviewed execution

- The assistant keeps up to six recent question/answer turns in app memory for follow-up context. **گفت‌وگوی تازه** clears that context. It is not persisted across app restarts.
- Persian replies use a shorter, natural conversational style. Device actions remain separate from AI answers: model output is never converted into an executable device command.
- Online Q&A and planning require a user-configured provider key. Only typed text or a locally generated speech transcript is sent to the selected provider; raw microphone audio, local files, screenshots, Hub credentials, and device telemetry are excluded from those prompts.
- The zero-cost-first provider chain is Google Gemini Free tier followed by OpenRouter's free-model route. Provider quotas and terms can change; review each provider's billing and data-use settings before use.
- Each proposed plan step passes local policy and requires separate owner confirmation. The app does not accept arbitrary shell commands or unrestricted cross-app control.

### Android boundaries and build

- Android 8.0 (API 26) or newer; this preview APK targets `arm64-v8a`.
- The preview package uses a separate `.preview` application ID, so it can coexist with the stable app. Permissions, provider keys, and app data are separate.
- Android can manually claim a Hub `app.launch` task only while the app is in the foreground. Each launch requires on-device approval and supports only fixed ChatGPT/browser aliases.
- Android does **not** support remote screenshots, arbitrary app control, unattended background task execution, or shared memory.
- This is a debug/preview APK, not a Play Store production release. Physical-device acceptance, live Hub Staging, and revocation/expiry acceptance remain pending.

Build and run the Android unit tests:
```bash
gradle --no-daemon :android:testDebugUnitTest :android:assembleDebug
```
The build downloads the pinned Whisper Tiny and Tiny-Ava assets, verifies their hashes, and bundles them into the APK. The output is under `android/build/outputs/apk/debug/`. See [Android quick start](docs/android-quickstart.md) for installation, permissions, and pairing.

Third-party notices and licenses are available in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and inside the app under Settings → **دربارهٔ صدا و مجوزها**.


## Development

    python -m pip install -e ".[dev]"
    python -m pytest

See docs/ROADMAP.md and docs/SECURITY.md. CI tests Windows and Linux with Python 3.11, 3.12, 3.13 and 3.14.

## Status

Windows version 0.2.0 provides owner-initiated Hub pairing, rotating scoped device credentials, local-first text inference, and push-to-talk. The Windows install bundle is built and its CLI entry point is verified by the main-branch CI workflow. The Windows Hub task consumer is merged on main in PR #49. PR #55 merged the L15 runtime-supervision slice and owner-confirmed Windows workspace/process operations. Exact-head CI, security and Android build checks passed before merge; physical Windows/Android and live Hub Staging acceptance remain pending. Android companion preview 0.9.0 includes bundled offline Whisper Tiny speech recognition, Tiny-Ava Persian/English speech output, contextual assistant chat, refreshed multi-accent UI, and foreground-only owner-approved Hub `app.launch` tasks. Physical-device and live Hub acceptance remain pending. Hub Staging and physical-device acceptance remain pending.


## SIA Android Preview 0.9.1

The Android launcher name is **SIA**, with a custom multicolor adaptive icon.

- Offline speech recognition is explicitly pinned to Persian (`fa`) to avoid short-utterance auto-language misclassification.
- Offline Persian speech output remains bundled and enabled by default.
- Say `سیا مرورگر را باز کن` to open the default browser, then `سیا گوگل را سرچ کن` to open Google.
- Say `سیا صفحه رو بخون` inside SIA's in-app browser to read the visible text of the current WebView page.
- Page reading is owner-triggered and local-only. It reads visible page text from SIA's own WebView (up to 6,000 characters), does not read form-field values, and is not uploaded to an AI provider or Hub. External apps are not inspected.
- Accessibility access is optional and used only for limited navigation controls; it is not required for in-app page reading. Usage Access is a separate optional capability for local app-usage reports; denying it does not disable voice capture, Persian TTS, or in-app page reading.
- No always-on microphone or background page monitoring is added.

