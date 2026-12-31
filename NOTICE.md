# Parts by others

| Part | Licence | Where |
| --- | --- | --- |
| [llama.cpp](https://github.com/ggml-org/llama.cpp) | MIT | in the APK |
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 1.13.8 | Apache-2.0 | in the APK |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) | MIT | in the APK, inside sherpa-onnx |
| [espeak-ng](https://github.com/espeak-ng/espeak-ng) | **GPL-3.0-or-later** | in the APK, inside sherpa-onnx |
| AndroidX, Media3, Hilt, OkHttp, Kotlin libraries, Apache Commons Compress | Apache-2.0 | in the APK |

The code in this repository is MIT. Because espeak-ng is part of the finished APK, **the APK as a whole is under the
GPL-3.0**: whoever passes it on must also offer its source, which this repository is. The voices need espeak-ng to turn
Indonesian and English text into sounds. An APK without it is possible with `-PUSE_STUB_NATIVE=true`, or later with
another text-to-sound part.

Models and voices are not in the APK. The app downloads them from their makers, each under its own licence, which
Asset Studio shows. Note that Qwen2.5 3B is licensed for non-commercial use only.
