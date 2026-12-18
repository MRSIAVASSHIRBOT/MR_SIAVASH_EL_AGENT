# Operational Capability Framework — Independent Device Agent

**Status:** Design and implementation targets; this document does not imply device acceptance or production readiness.

EL_AGENT is a local-first Windows/Android agent that remains independently useful without Hub access.

## Capabilities to apply
- **GPI:** Convert user commands into typed local task descriptions with intent, parameters, constraints, bounded execution and expected result.
- **AWI:** Local workflow loop: understand → plan → check permissions/risk → execute allowed typed actions → inspect outcome → correct/recover safely → report completion. Local task scheduler and runtime own execution.
- **CGI:** Detect missing local permissions, unavailable APIs, unsupported OS actions, missing models, offline dependencies, battery/network/resource limits, Hub pairing/configuration and verification gaps. Suggest safe remediation or offline alternatives.
- **PAIOS:** Coordinate local tasks, priorities, scheduler, memory, tools, policy, diagnostics, integrations, task state and user-visible reporting.
- **Memory/continuity:** Device-local memory is canonical for standalone use; scoped encrypted sync is optional and consent-driven. Separate task history, preferences, knowledge and transient context.
- **Provider/tool intelligence:** Select local or explicitly enabled remote providers according to settings; never silently route local/private requests to cloud. Model output is untrusted.
- **Self-evaluation/recovery:** Typed outcomes, time/resource bounds, cancellation, idempotency, retry limits, checkpointing where useful, and safe rollback/compensation.
- **Security:** Capability allowlist, schema validation, user confirmation for sensitive or externally consequential actions, audit without secrets, least privilege, expiry/revocation and safe defaults.

## Constraints
No unrestricted shell, arbitrary scripts/executable paths, hidden surveillance, arbitrary network/file access, unreviewed remote control or automatic consequential external actions. Hub pairing remains optional and cannot disable local policy.

## Acceptance targets
- Standalone core functions when Hub/cloud/network is unavailable.
- Plans and tool requests are typed and bounded.
- Capability gaps are reported accurately and safely.
- Local/cloud routing is explicit and testable.
- Sensitive actions have appropriate confirmations and audit.
- Offline, timeout, permission denial, cancellation, duplicate task and recovery scenarios are covered by tests; real-device acceptance is separately recorded.


## Android owner-granted capabilities (2026-12)

The Android build uses explicit owner-controlled access paths. It does not request every permission at first launch.

### Implemented in the Android preview
- Per-permission requests for microphone, contacts, phone calls, and notifications.
- A permission center linking to Android's Accessibility, Notification Listener, modify-system-settings, usage-access, notification-policy, and exact-alarm screens.
- Accessibility navigation limited to explicit owner commands: Back, Home, Recents, Notifications, Quick Settings, and vertical scrolling. The service does not retrieve window content, inspect UI text, or click arbitrary controls.
- Notification previews held in a bounded in-memory cache on the device. They are not written to disk, sent to an AI provider, or sent to the Hub.
- Media volume control and, after owner-granted WRITE_SETTINGS access, screen brightness control.
- Wi-Fi, internet, Bluetooth, and volume settings panels. These open Android UI; they do not bypass platform restrictions to toggle protected radios.

### Not implemented / platform-gated
- Always-on hotword capture: microphone foreground-service and while-in-use restrictions apply; a user-visible foreground session or supported assistant-role integration is required.
- Full SMS inbox management and receiving: requires a complete default-SMS role implementation. Sending an SMS through a privileged background path is intentionally not exposed.
- Full dialer/in-call interface: requires a compliant default Dialer role and a full InCallService.
- Device-wide policy management, protected secure settings, silent installation, unrestricted app-private-data access, and privileged telephony APIs are unavailable to an ordinary sideloaded app.
- Generic autonomous screen operation is deliberately excluded. Google Play prohibits Accessibility-based autonomous agents that independently plan and execute actions; any future UI automation must remain narrow, transparent, and directly owner-commanded.
- Wi-Fi toggling by an ordinary app is restricted on Android 10+; use the official system panel. Other radio controls vary by OS/OEM.
- Manage-all-files access is not requested: it is not needed for the current file picker, and it still cannot access other apps' private directories.

All sensitive previews are local-only. Any future capability that transmits contact, notification, location, media, or screen content must get its own explicit disclosure and opt-in.


### Local reminders (Android preview)
- Explicit Persian/English relative reminders are parsed only when addressed to the local wake word.
- Reminders are stored synchronously in the app's private local preferences before scheduling, with a 100-item cap; alarms are inexact and power-aware.
- The owner can list reminders or cancel all after an explicit confirmation.
- Notification permission is requested when a reminder is created; if permission is later revoked, the reminder remains stored and is rescheduled when the app returns to the foreground.
- Android reboot and package-replacement broadcasts restore pending schedules. Delivery timing is approximate and subject to Android power policy.
- Reminder phrases are limited to one minute through seven days and 120 characters. This is not a guaranteed exact alarm service.
- Launcher branding uses a custom adaptive EL monogram in the Android launcher resources.


### Usage insights and Do Not Disturb
- With owner-enabled Usage Access, EL_AGENT displays a local-only summary of up to 12 apps using Android's daily UsageStats aggregates. The query overlaps the recent 24-hour window, but Android's daily buckets are not guaranteed to equal an exact rolling 24-hour total. The report is not attached to AI requests and is not synced to Hub.
- With owner-enabled Notification Policy Access, explicit voice or UI commands can set Android's interruption filter to NONE or ALL. Without this special access, EL_AGENT opens the official settings page and does not change DND.


### Owner-triggered camera capture
- The explicit wake-word command for taking a photo launches the system camera through ACTION_IMAGE_CAPTURE; EL_AGENT does not request the CAMERA runtime permission or access the camera sensor directly.
- A MediaStore destination is created under Pictures/EL_AGENT and shared with the selected camera app through a scoped content-URI grant.
- On Android 9 and earlier, legacy shared-storage permission is requested only when the owner invokes camera capture. Android 10+ uses scoped MediaStore insertion without broad storage access.
- If the owner cancels, the camera app is unavailable, or no decodable image is returned, the temporary MediaStore row is deleted.
- A successful camera result is checked with bounds-only image decoding (positive width and height); the full image is not loaded into memory just for validation.


### Explicit media transport controls
- With owner-enabled Notification Listener access, EL_AGENT discovers active Android media sessions and sends supported play, pause, next, and previous transport commands.
- The implementation checks the media session's advertised transport actions before sending commands. If no compatible active session exists, it reports that no action was taken.
- No track title, notification text, message body, or media content is read or forwarded for this feature.
