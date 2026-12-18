THIRD-PARTY NOTICES — EL_AGENT Android Preview 0.9.0

1) Tiny-Ava v2 speech model weights
- Required attribution: "Powered by tiny-ava (Mehdi Allahyari / OncillaAI)".
- License: Creative Commons Attribution 4.0 International (CC BY 4.0).
- Source: https://huggingface.co/mehdi-hf/tiny-ava
- The model weights are bundled unmodified. EL_AGENT integrates the model through ONNX Runtime.
- License text: https://creativecommons.org/licenses/by/4.0/

2) Tiny-Ava Android frontend code
- Source: https://github.com/mallahyari/tiny-ava
- License: Apache License 2.0.
- Adapted frontend components are included in PersianPhonemeMapper.kt, PersianTextNormalizer.kt, PersianKeyboardPhonemes.kt, LanguageSpanSplitter.kt, and EnglishPhonemizer.kt.
- The Apache 2.0 license is bundled as TINY_AVA_APACHE_2.0.txt.

3) Persian G2P Tiny model
- License: MIT.
- Source: https://huggingface.co/mehdi-hf/persian-g2p-tiny
- Original model copyright: 2025 Elnaz Rahmati.
- Base model: google/byt5-small (Apache 2.0, Google LLC).
- Research/data credit: Elnaz Rahmati, Mahta Fetrat Qharabagh et al.
- MIT license text is bundled as PERSIAN_G2P_MIT.txt.

4) ONNX Runtime Android 1.20.0
- Source: https://github.com/microsoft/onnxruntime
- License: MIT, copyright Microsoft Corporation.
- License text is bundled as ONNX_RUNTIME_MIT.txt.

Tiny-Ava model source assets are pinned to commit:
188fd27c7df8a3672f06ccc172885916256b87e6
