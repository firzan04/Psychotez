# Where the build brief and the specifications differ

The build brief describes the whole app in one document. Later specifications (question database, adaptive
practice, interactive screens, personality instruments, and a full plan that joins them) go deeper and sometimes
decide differently. Phase 1 follows
the specification in each case, because it is newer and more detailed. Nothing here is hard to change.

## Decided in phase 1

| Topic | Brief | Specifications | In the code |
| --- | --- | --- | --- |
| Target Android version | 35 | 36 | 36. Compiled against 37.1, which the current AndroidX libraries ask for |
| Databases | One Room database with 16 tables | `content.db` (replaceable) and `progress.db` (backed up) | A third small file, `device.db`, for the two tables that describe this phone: packs and audio check |
| Database library | Room 2 | Room 3 with its own SQLite | Room 3 |
| Processor flags | `-march=armv8.2-a+dotprod+fp16` for everything | Not mentioned | None for the app. llama.cpp is built in several versions and loads the best one at start: the same speed on the Helio G96, and no crash on older phones |
| Background camera and microphone | Permissions for both services | Recording stops when the app leaves the screen | Both service permissions left out. Camera and microphone themselves are declared, and nothing asks for them yet |
| Space check before a download | 2.3 times the file size | The exact need | The exact need for every pack in the catalogue, 2.3 times for others |
| Theme | Black background | Light and dark colours | Black for now. The two sets have to be merged in the design system of phase 5 |

## Decided in phase 1, brief unclear or outdated

| Topic | Brief | In the code |
| --- | --- | --- |
| sherpa-onnx version | Not given | 1.13.8. Version 2 dropped espeak-ng, and without it the Indonesian and British voices cannot read text |
| Boot permission | Listed | Declared. Downloads restart through WorkManager, because Android 15 forbids starting a download service at boot |
| `FAILED_DISK_SPACE` | Delete the partial file | Kept, so that a finished download of 1 GB is not lost when there is no room to unpack it |
| FFmpeg for sound files | "Software extension fallback" | Android's own decoders with fallback between them. The FFmpeg extension has to be built separately and is not needed for the usual formats |
| Australian voice | Part of the voice pack | No free offline voice was found. The phone's own Australian voice is used |
| Video coaching pack | Sample videos | No source with a free licence is known. Asset Studio has a category for it, without content |

## Still to decide, before the phase that needs it

| Topic | Brief | Specifications | Phase |
| --- | --- | --- | --- |
| API key storage | `EncryptedSharedPreferences` | Not mentioned | 2. That library is deprecated. Android Keystore with a small encrypted file does the same |
| Start of a practice day | 00:00 WIB | 03:00 local time | 2 |
| Length of the three daily levels | 5 to 10, 30 and 60 minutes | 10, 25 and 45 minutes | 2 |
| Comparing with others | Percentiles | Never a percentile, because there is no norm group | 4 |
| Text search | FTS5 | Defined in the question database | 2 |
