# Android companion quick start

## Requirements
- Android 8.0 (API 26) or newer.
- ARM64 device (`arm64-v8a`); this preview does not package other Android ABIs.
- This is preview 0.9.0. The debug APK uses a separate `.preview` package ID and can coexist with the stable app; settings, API keys, and permissions are separate.
- A Hub deployment reachable from the phone over HTTPS.
- Android Studio with JDK 17, or Gradle 8.9 with Android SDK 35.
- A Hub owner account. Do not put the owner's bearer token in the Android app.

## Build
From the repository root:

```bash
gradle --no-daemon :android:testDebugUnitTest :android:assembleDebug
```

Install the debug APK on your own Android device using Android Studio or:

```bash
adb install -r android/build/outputs/apk/debug/android-debug.apk
```

The build downloads the pinned Whisper Tiny and Tiny-Ava model assets, verifies their Git blob hashes, and bundles them into the APK. The GitHub Android workflow runs unit tests and builds the debug APK artifact. This is a debug/preview build, not a Play Store production release.

## Pairing
1. Open MR SIAVASH EL AGENT on Android and copy the displayed Device ID.
2. Sign in to your Hub owner account and obtain an owner access token through the normal Hub login flow.
3. Create a one-time pairing challenge from the owner-authenticated Hub API. Use the Android Device ID shown in the app:

```bash
curl --request POST "https://YOUR-HUB-ORIGIN/devices/pairing-challenges" \
  --header "Authorization: Bearer YOUR_OWNER_ACCESS_TOKEN" \
  --header "Content-Type: application/json" \
  --data '{
    "device_id": "ANDROID_DEVICE_UUID",
    "platform": "android",
    "label": "My Android phone",
    "advertised_capabilities": ["device.heartbeat", "app.launch"],
    "scopes": ["device.heartbeat", "app.launch"]
  }'
```

4. Copy the returned one-time `pairing_code` into the Android app, enter the same HTTPS Hub origin, and tap **اتصال به Hub**.
5. The app exchanges the code directly with Hub. The code is not stored. Device credentials are encrypted using an AES-GCM key held by Android Keystore.
6. Tap **بررسی اتصال** to verify connectivity. WorkManager schedules a network-constrained periodic heartbeat; Android controls the exact execution time to preserve battery.

The owner chooses the scopes in the pairing challenge. Device-advertised capabilities do not grant permissions. For this preview, request only `device.heartbeat` and `app.launch`. Do not grant `screen.capture`: Android does not implement remote screenshot capture. The app rejects any scope outside this exact set.

## Local actions
- **Open ChatGPT** opens the installed ChatGPT Android app when available; otherwise it opens the official `https://chatgpt.com/` website.
- **Open browser** opens a web page using the Android default browser.

These are foreground, user-tapped actions. Android background activity-launch restrictions are respected.

## User-selected local text files

Tap **انتخاب و پیش‌نمایش فایل متنی** and choose a document in Android's system picker. The app uses the Storage Access Framework; it does not request broad storage access. Only text and the supported structured-text MIME types are previewed. Reads are limited to 64 KiB and displayed output to 12,000 characters. Invalid UTF-8, binary content, PDF, and unsupported file types are rejected. Read access is persisted only when the document provider explicitly returns both read and persistable grants; otherwise the temporary picker grant is used for the current session. The contents remain on-device and are not included in cloud chat or Hub requests.

## Online assistant and reviewed execution (Android 0.9.0)

The planner uses a zero-cost-first provider chain. It does not use the legacy OpenAI API key and has no paid-provider fallback.

1. In the Planner panel, enter a Google Gemini API key and/or an OpenRouter API key using the matching **ذخیره امن کلید** control.
2. The default order is Google Gemini API Free tier (`gemini-4-hydrogen`), followed by OpenRouter's free-model router (`openrouter/free`). Only providers with a locally saved key are attempted.
3. Keep the Google AI Studio project on the Free tier with billing disabled. The app cannot inspect the project's billing configuration, so it cannot guarantee zero cost if billing is enabled. OpenRouter is restricted to a free model route; quotas and availability may change.
4. When a provider fails, the same typed request may be sent to the next configured provider. Free-tier providers may process prompts under their own data-use terms; do not submit sensitive or confidential information.

When **بررسی درخواست** is tapped, only the text typed into the planner request field and the fixed system prompt are sent to the configured free provider. Selected files, microphone audio, screenshots, Hub credentials, and local memory are excluded. The app validates the returned JSON locally and displays a plan; no step runs automatically. The Q&A assistant keeps up to six recent turns in app memory for follow-up context. Tap **گفت‌وگوی تازه** to clear it. This context is not persisted across app restarts.

Each proposed step must pass the local capability policy and requires a separate owner confirmation before execution. Supported operations are limited to:
- `open_app`: only the existing `chatgpt` and `browser` aliases
- `open_url`: HTTPS only, without embedded credentials
- `read_selected_document`: no path is accepted; a user must choose a document through Android's picker
- `show_text`: bounded plain text

Unknown fields, unsupported operations, invalid URLs, duplicate IDs, forward dependencies, excessive output, and malformed plans are rejected. App launches and HTTPS navigation are dispatched through Android intents and remain pending until the owner returns and explicitly confirms the result. Document steps use the system picker and verify the returned read grant. A failed step stops the rest of the plan. Execution state is held only in memory; closing or restarting the app discards it rather than resuming device actions.

The legacy OpenAI key may remain in encrypted local storage for compatibility, but this planner does not call the OpenAI API. No paid API request or automatic provider upgrade is performed by this planner.


## Owner-approved Hub app-launch tasks

The Tools screen includes **بررسی کارهای جدید** for a paired device with the owner-granted `app.launch` scope. Claiming is manual and only available while the app is in the foreground. Each supported ChatGPT/browser launch is shown in a separate approve/reject dialog; no app opens before approval. Android does not accept remote screenshots or background-launch tasks. The Hub lease and the task's execution deadline are checked before an outcome is reported. If the action exceeds its deadline or lease, the result is left unknown and is never replayed. The timeout is an outcome-reporting deadline, not a mechanism that can forcibly stop an Android intent. This consumer was implemented in [EL_AGENT PR #25](https://github.com/MRSIAVASSHIRBOT/MR_SIAVASH_EL_AGENT/pull/25), merged on 2026-11-23, and is present on the current main branch. It remains a limited preview and still requires a deployed Hub, live Staging round-trip and physical-device acceptance.

## Disconnect
Tap **قطع اتصال این دستگاه** to erase the stored Hub credentials while preserving the installation's Device ID. Then revoke the device from the Hub owner device registry. Local unpairing alone does not revoke the server-side device record.

## Offline voice (preview 0.9.0)

**Speech-to-text**
- Whisper Tiny is bundled in the APK and runs locally. Press **🎙 صحبت با سیا** to start a foreground capture; it does not listen continuously.
- Android's on-device recognizer may be used as a fallback on supported Android 12+ devices. Microphone permission is requested at runtime.
- There is no always-on wake-word listener and no cloud speech-recognition fallback.

**Text-to-speech**
- Tiny-Ava v2 and the Persian G2P model are bundled in the APK. Persian and English replies are synthesized locally through ONNX Runtime; a Persian system TTS voice is not required.
- Persian voice is enabled by default. Choose **پریسا** or **مانا** in Settings. Speed, volume, pause, resume, stop, and enable/disable controls are available.
- The model is loaded the first time speech is played to reduce startup memory use. The first spoken response may take longer while the model initializes.
- Speech synthesis does not upload text or audio. Online Q&A is separate: typed questions or locally generated speech transcripts are sent to the configured provider, while raw microphone audio is not sent.
- Voice-model attribution and license notices are available in Settings → **دربارهٔ صدا و مجوزها** and in THIRD_PARTY_NOTICES.md.

**Contact calls**
- Say a contact's name in an explicit call command. EL_AGENT searches the on-device contacts list after Android grants READ_CONTACTS.
- If multiple contacts or numbers match, choose the intended entry. Android's CALL_PHONE permission is required before a call can be placed.
- No saved quick-contact setup is required; contact lookup is based on the name in the command.

## Current limitations
This is an Android companion preview, not full Android remote-control. Screenshot capture requires a separate Android MediaProjection consent flow and foreground service, so it is not enabled. The manual foreground-only Hub app.launch consumer was merged in PR #25 on 2026-11-23 and is present on current main. It has not yet passed live Hub Staging or physical-device acceptance. The app does not perform arbitrary shell commands, hidden monitoring, unrestricted file access, or background UI interaction.
