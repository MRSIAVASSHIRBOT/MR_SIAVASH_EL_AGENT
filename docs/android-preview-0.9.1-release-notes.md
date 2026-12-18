# SIA Android Preview 0.9.1

## User-visible changes
- Launcher name changed to **SIA** and the adaptive icon redesigned with a dark navy base and turquoise, violet, and amber monogram.
- Offline Whisper command recognition is pinned to Persian (`fa`) rather than automatic language detection. This is intended to prevent short Persian utterances from being misclassified as English.
- Added an in-app browser with address/search input, back, reload, one-shot voice capture, and explicit page-reading controls.
- Voice workflow:
  1. In SIA, say `سیا مرورگر رو باز کن`.
  2. In the SIA browser, tap the microphone and say `سیا گوگل رو سرچ کن`.
  3. After the page loads, tap the microphone and say `سیا صفحه رو بخون` (or tap **خواندن صفحه**).
- Page text is extracted from SIA's own WebView only after the explicit command. It is bounded to 6,000 characters, reads visible body text rather than form-field values, and is not sent to an AI provider or Hub.
- The microphone is not always-on. Each voice command requires a tap on the microphone control.
- The Accessibility service remains navigation-only and does not retrieve other apps' window content. It is not required for reading pages in SIA's browser.
- Usage Access remains optional for local app-usage reports. Denying it does not disable speech recognition, Persian TTS, or SIA browser reading.

## Known limitations
- The built-in browser uses Android WebView; some websites may block embedding or expose little readable text.
- The page reader speaks up to 1,100 characters per request. Longer pages are truncated for this preview.
- Persian recognition is forced to Persian. English-language speech commands are not supported by this speech-capture mode.
- ARM64 only; Android 8.0 / API 26 or newer.
- Physical-device acceptance testing remains necessary for microphone capture, Whisper accuracy, WebView behavior, TTS quality, and OEM-specific permission screens.
