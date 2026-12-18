# EL_AGENT Android Preview 0.9.0

**Status:** Preview/debug build. Not a production or Play Store release.

## What changed

- New home screen with a layered navy/indigo hero, cyan/violet/amber accents, and quick actions for time, battery, flashlight, and tools.
- Tools are grouped by permissions, reminders, camera, and media.
- The AI tab now includes a conversational chat workspace, up to six recent in-memory turns for follow-up context, a clear-conversation action, and the reviewed execution planner.
- Device calls resolve the contact from the spoken name on the phone. Ambiguous matches require the user to choose. No saved quick-contact setup is required; the name in the command drives the search.
- Bundled Whisper Tiny provides local speech-to-text after the user presses the microphone button.
- Bundled Tiny-Ava v2 provides offline Persian and English text-to-speech. Persian voices Parisa and Mana are selectable; speech is enabled by default.
- Speech controls include enable/disable, speed, volume, pause, resume, and stop. The model loads on first use to reduce startup memory use.
- Third-party voice attribution and license notices are accessible in Settings.

## Privacy and network behavior

- Whisper transcription and Tiny-Ava speech synthesis run locally.
- Raw microphone audio is not sent to online AI providers.
- If the user asks an online AI question by typing or speaking, the typed text or locally generated transcript is sent to the configured provider. The voice audio itself is not sent.
- Contact lookup runs locally through Android Contacts after permission is granted.
- Online AI requires a user-configured provider key. Provider age requirements, billing, and data policies must be followed.

## Requirements and limitations

- Android 8.0 (API 26) or newer.
- ARM64 only.
- Preview package ID is separate from the stable app; permissions, keys, and app data are separate.
- No always-on wake-word listener.
- No unrestricted cross-app automation, arbitrary screen reading, or unattended Hub task execution.
- Android still controls protected permissions and settings.
- GitHub CI can validate compilation and unit tests, but it does not replace testing on the target phone. Physical-device acceptance remains pending.

## Attribution

Powered by tiny-ava (Mehdi Allahyari / OncillaAI). See THIRD_PARTY_NOTICES.md for the Tiny-Ava, Persian G2P, ByT5, and ONNX Runtime license details.
