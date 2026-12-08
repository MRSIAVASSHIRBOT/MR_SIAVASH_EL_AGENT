# MR_SIAVASH_EL_AGENT

**Personal Digital Operator — Windows desktop + Android companion preview**

**Operational capabilities:** [AWI, GPI, CGI, PAIOS, gap detection, planning, self-evaluation, quality and security requirements](docs/OPERATIONAL_CAPABILITIES.md).

A device-side companion for the MR_SIAVASH ecosystem. Windows provides the local API, CLI, desktop control center and local scheduler. On main, the Windows Python Hub client is heartbeat-only and does not claim or complete Hub tasks; this review branch adds a bounded outbound Hub task consumer for Windows, gated by separately granted owner scopes and Windows Credential Manager-backed credentials. The Android companion retains owner-initiated Hub pairing, encrypted credentials, periodic heartbeat, a locally validated AI planner, optional offline models, and a merged foreground-only owner-approved Hub app.launch consumer. Live Hub Staging and physical-device acceptance remain pending.

> **Canonical portfolio alignment (2026-11-27):** EL_AGENT is a first-class product in the four-product ecosystem, with independent local/device execution ownership for Windows and Android. HUB integration is optional and must not be required for core local operation. See [ADR-0051](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_HUB_AI/blob/main/docs/architecture/decisions/ADR-0051-four-product-ecosystem-scope-and-telegram-ownership.md), [G0–G12 governance](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_HUB_AI/blob/main/docs/GOVERNANCE_PRODUCT_STRATEGY_G0_G12.md), [D0–D14 phase gates](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_HUB_AI/blob/main/docs/roadmap/FOUR_PRODUCT_TECHNICAL_PHASES.md), [requirements](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_HUB_AI/blob/main/docs/requirements/ECOSYSTEM_REQUIREMENTS.md), and [ownership RACI](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_HUB_AI/blob/main/docs/governance/OWNERSHIP_RACI.md).


## What works in this MVP

- Local API bound to 127.0.0.1 only; no LAN or public listener.
- Random local bearer token and authenticated control endpoints.
- Explicit screenshot capture saved locally.
- Launch Notepad, Calculator, Explorer, the default browser on a blank page, or ChatGPT at its fixed official URL.
- Schedule one of those app launches up to 30 days ahead.
- List and cancel pending scheduled tasks.
- Desktop control center with task listing/cancellation and ISO-8601 scheduling.
- A deterministic Persian/English command parser for a small allowlist (e.g. «اسکرین‌شات بگیر» and «برو داخل چت جی پی تی»); unknown commands are rejected.
- CLI commands so everyday use does not require Swagger or custom scripts.

MR_SIAVASH_HUB_AI is the authority for device identity, scoped credentials, registry, revocation, task policy, and device health. In this review branch, the Windows task consumer polls only after the owner separately grants the exact executable action scope; heartbeat-only pairing never polls. app.launch is restricted to fixed aliases, while screen.capture additionally requires task-level owner confirmation. Android continues to claim tasks manually in the foreground and requires on-device approval. Live Staging, revocation/expiry, and physical-device acceptance remain release gates. Shared memory synchronization is not enabled.

## Requirements

- Windows 11 recommended (Windows 10 may also work)
- Python 3.11+
- A signed-in desktop session for screenshots and interactive app launches

## Install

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
         advertised_capabilities = @("device.heartbeat", "app.launch", "screen.capture")
         # Least-privilege default: heartbeat only.
         # Add "app.launch" only when this device should accept fixed app-launch tasks.
         # Keep "screen.capture" separate; every screenshot task requires confirmation.
         scopes = @("device.heartbeat")
       } | ConvertTo-Json
       $Challenge = Invoke-RestMethod -Uri "$HubUrl/devices/pairing-challenges" -Method Post -Headers @{ Authorization = "Bearer $env:MRHUB_OWNER_TOKEN" } -ContentType "application/json" -Body $Payload

4. Pair locally. The command prompts for the short-lived code without echoing it:

       .\.venv\Scripts\el-agent.exe pair --hub-url $HubUrl

5. Check pairing and granted scope:

       .\.venv\Scripts\el-agent.exe hub-status

Once paired, the Windows client sends minimal heartbeat metadata. Its task consumer is present on `main`, but remains idle while the device has only the default `device.heartbeat` scope. To enable fixed application launches, create the pairing challenge with both `device.heartbeat` and `app.launch`; the consumer accepts only the fixed aliases Notepad, Calculator, Explorer, browser, and ChatGPT. Grant `screen.capture` only as a separate decision; every screenshot task also requires task-level owner confirmation. The Windows worker never accepts shell commands, arbitrary executable paths, caller-supplied URLs, or general file/process control.

Android's consumer is implemented and merged in [PR #25](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_EL_AGENT/pull/25): it claims tasks only after an explicit foreground tap and requires an on-device approve/reject dialog. Android accepts only ChatGPT/browser aliases and never accepts remote screenshots or background launches. Both consumers still require a deployed Hub API, an owner-approved live pairing/scope round-trip, and physical-device acceptance.

To disconnect, run el-agent unpair to remove local credentials, then revoke the device from the Hub owner device registry using DELETE /devices/{device_id}. Local unpairing alone does not revoke the Hub-side device record. If you later need to pair this installation again after revocation, run el-agent reset-device-id and type RESET; this creates a new device identity without changing any existing Hub audit history.

Optional: start the local Agent automatically after this Windows user signs in (no administrator elevation required):

    .\\install-startup.ps1

Remove that startup task at any time with:

    .\\uninstall-startup.ps1

This startup option runs the loopback-only API in the background; it does not enable remote access. The API documentation is available locally at http://127.0.0.1:8765/docs.

## Security boundaries

- The local API is loopback-only; no inbound remote-control transport is exposed. The Windows Hub consumer on `main` is outbound-only, owner-scoped, capability-limited, heartbeat-only by default, and polls only when `app.launch` or `screen.capture` is explicitly granted. Screenshot tasks require task-level owner confirmation. Android's task consumer is outbound-only, foreground-only, and gated on explicit on-device approval, Hub deployment and physical-device acceptance.
- Every control endpoint requires bearer authentication.
- Screenshot capture is explicit and files remain on the local device.
- Application launch is restricted to fixed aliases; no arbitrary shell, script, executable path, arguments, or caller-supplied URL is executed.
- Scheduled actions are limited to the same allowlist and are visible/cancellable.
- No keystroke logging, hidden monitoring, credential extraction, unrestricted file access, or unattended external messages/publishing.
- Run as the normal desktop user, not elevated administrator.

## Android companion preview

The native Android project is in `android/`. It adds stable per-installation identity, Android Keystore AES-GCM credential storage, owner-initiated Hub pairing, HTTPS-only Hub communication, short-lived token refresh, a WorkManager heartbeat, and explicit local ChatGPT/browser launch.

### Planner and local models

- The AI Planner creates bounded typed plans and validates every proposed operation on-device before an execution session is created.
- The zero-cost-first online provider chain is Google Gemini API Free tier (`gemini-4-hydrogen`) followed by OpenRouter's free-model router (`openrouter/free`). Only locally saved keys are used; there is no paid-provider fallback, automatic upgrade, or credit purchase. The Google project must remain on the Free tier with billing disabled; the app cannot inspect billing settings. Provider quotas and privacy terms can change, and free-tier prompts may be used to improve provider services. Do not submit sensitive information.
- Each execution step requires a separate owner confirmation and passes the Android capability policy. External intents remain pending until the owner returns and acknowledges the result; selected documents are read only after the Android system picker grants read access.
- Optional offline Whisper and GGUF models can be imported from an owner-selected file into app-private storage. The importer enforces file-size bounds and container magic, but these structural checks are not a cryptographic authenticity guarantee. Use only model files from trusted sources.
- Planner requests contain only the typed text prompt. Files, microphone audio, screenshots, Hub credentials, and local memory are excluded.

### Voice and Hub task boundaries

- Push-to-talk uses the device's on-device recognizer where supported; microphone permission is requested at runtime, each capture is bounded, and listening stops when the activity leaves the foreground. There is no always-on wake-word detection or cloud speech fallback.
- A recognized call command only opens a confirmation dialog. A separate tap on **تماس** and Android's `CALL_PHONE` runtime permission are required before a call to the owner-selected contact can start.
- Android can manually claim a Hub `app.launch` task from the Tools screen while the app is in the foreground. Each launch requires an explicit approve/reject dialog and supports only ChatGPT/browser. Android does **not** support remote screenshots, arbitrary app control, unattended background task execution, or shared memory.
- Physical-device acceptance, Hub Staging round-trip, and revocation/expiry acceptance remain pending.

Build a debug APK:
```bash
gradle --no-daemon :android:assembleDebug
```
The APK is written to `android/build/outputs/apk/debug/android-debug.apk` (the exact generated filename may include the module name). See [Android quick start](docs/android-quickstart.md) for pairing and installation notes.

## Development

    python -m pip install -e ".[dev]"
    python -m pytest

See docs/ROADMAP.md and docs/SECURITY.md. CI tests Windows and Linux with Python 3.11 and 3.12.

## Status

Windows version 0.2.0 provides owner-initiated Hub pairing, rotating scoped device credentials, local-first text inference, and push-to-talk. This review branch adds a Windows Hub task consumer with explicit action-scope gating, bounded leases, strict completion validation, and no-replay handling; it is not yet merged or Staging-accepted. Android companion preview 0.5.0 includes the merged foreground-only Hub app.launch consumer from PR #25, a reviewed AI planner, optional offline models, and explicit call confirmation. Hub Staging and physical-device acceptance remain pending. A clean Windows 11 installation and live screenshot/application-launch acceptance test are also pending. The scheduled ChatGPT shortcut opens ChatGPT only; it does not send prompts or automate a conversation. Shared memory, browser extension, and cloud scheduling remain planned.


## Telegram and four-project integration

The supported control path is **Telegram Bot → Cloudflare signed queue → local EL_AI consumer → scoped HUB API → HUB device-task queue → EL_AGENT**. The Website remains the public information and launch portal; it links to the Telegram Bot and Agent project but does not call private HUB endpoints or keep device credentials in the browser.

- EL_AI and EL_AGENT are paired with HUB as separate clients. Their credentials and scopes are independent; pairing the bot does not pair a device.
- The bot can list paired device metadata and request a fixed `app.launch` action only through the new scoped Telegram integration contract. It never receives the device bearer token or refresh token.
- The Telegram client needs the explicit `devices:read` / `devices:run` scopes. HUB additionally checks the owner's `device.registry.read` and `device.app_launch` grants, and the selected device must itself have `app.launch`.
- Windows and Android claim device tasks through their existing outbound HUB consumers. Android also requires the local foreground approval dialog. A queued task is not proof of execution; inspect the HUB task status and treat ambiguous/expired outcomes as unknown.
- The companion setup and end-to-end command guide is maintained in [EL_AI's Cloudflare/Hub/EL_AGENT bridge runbook](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_EL_AI/blob/main/docs/operations/cloudflare-local-agent-bridge-runbook.md). This cross-repository feature is delivered through coordinated, reviewable PRs; production pairing and physical-device acceptance are separate owner steps.
