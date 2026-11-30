# Voice input setup

MR_SIAVASH_EL_AGENT uses explicit push-to-talk. The microphone is not opened at startup, audio is not uploaded, and speech is not allowed to bypass the Agent's deterministic command and capability policies.

## Android: use the imported offline Whisper model

The main **«صحبت با سیا»** action now prefers an installed Whisper model instead of depending on the phone's built-in Persian speech service.

1. Open **ابزارها** → **مدیریت مدل‌های آفلاین**.
2. Import the multilingual Whisper Tiny model from the official whisper.cpp project. Whisper Base is also supported, but it needs more memory and CPU time.
3. Return to the home screen and press **«صحبت با سیا»**.
4. Wait for the message that the microphone is active, speak a short command in Persian, then press Stop. The capture is limited to eight seconds.
5. The transcript is passed to the existing allowlisted voice-intent resolver. Unknown or ambiguous text is rejected.

The selected Whisper model is stored in app-private storage. The original file selected in Android's file picker is not deleted. Whisper runs locally through the already packaged whisper.cpp JNI runtime and is configured for Persian (fa). The smallest installed Whisper model is preferred. If no Whisper model is installed, the Agent falls back to Android's on-device recognizer when that service is available; this fallback is limited to 15 seconds. No cloud speech fallback is used.

A physical Android test is still required to confirm microphone permissions, model loading, Persian accuracy, memory use, and latency on the target phone.

## Windows: built-in local Vosk engine

Activate the project's virtual environment, then install the optional voice dependencies:

    python -m pip install -e ".[voice]"

Download a Persian Vosk model from the official model catalogue:
https://alphacephei.com/vosk/models

Extract the model directory to a stable local path, for example:

    C:\AI\Models\vosk-model-small-fa

Set the model path in the same PowerShell session used to launch the Agent:

    $env:EL_AGENT_VOSK_MODEL = "C:\AI\Models\vosk-model-small-fa"

The value must point to the extracted model directory itself, not the ZIP file or its parent directory. Run el-agent voice-check to verify the Python packages and configured model before opening el-agent gui.

In the desktop control center, press **شروع ضبط صدا**, speak one supported Persian or English command, then press **پایان ضبط**. Capture stops automatically after 15 seconds. The existing fixed allowlist supports opening Notepad, Calculator, Explorer, the browser, or ChatGPT, and taking an explicit local screenshot. Unknown commands are rejected.

## Optional Windows dictation with VoxaLocal

VoxaLocal can be used as a separate offline dictation application while the Agent's command field is focused:

1. Install the Windows desktop release from the official [VoxaLocal releases page](https://github.com/amirrezamortazavifard/VoxaLocal/releases).
2. Open the Agent control center and click inside the **فرمان سریع فارسی / English** command field.
3. Press VoxaLocal's default **Ctrl + Shift + B** shortcut to start/stop Quick Dictation. VoxaLocal pastes the recognized text into the focused command field.
4. Review the pasted text, then press Enter. The Agent still checks the text against its own fixed allowlist before doing anything.

This is an external dictation workflow, not a native Agent API integration. The inspected VoxaLocal release does not expose a documented command-line or stable external IPC contract for direct audio submission by the Agent.

## Licensing boundary for a future native TinyASR integration

VoxaLocal and its vendored TinyASR engine declare **GPL-3.0-or-later**. The Agent's Python package metadata currently declares MIT. Directly linking TinyASR into the Agent or redistributing a combined binary needs an explicit licensing decision and a source-distribution review. Do not copy TinyASR source, libraries, or VoxaLocal binaries into the Agent's normal package until that review is approved. The separate Windows dictation workflow above does not link TinyASR into the Agent.

## Privacy and limitations

- The microphone is opened only after an explicit foreground user action and microphone permission where required.
- No ambient wake-word listening is enabled.
- Audio buffers are held in memory and discarded after transcription; raw audio is not retained by default.
- Android Whisper capture is limited to eight seconds. The Windows Vosk capture is limited to 15 seconds.
- Windows speech output uses the installed local system voice. Persian pronunciation depends on whether a suitable voice is installed.
- CI can validate code and packaging, but real microphone hardware and speech accuracy require acceptance testing on the target device.
