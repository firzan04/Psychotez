# Psychotez

An Android app for practising psychometric tests, assessments and interviews, in Indonesian and English. It works
offline and is tuned for the POCO M4 Pro 4G. The app is called **AssessForge Pro Edge**.

This is phase 1 of 5, the foundation:

- **Asset Studio** downloads AI models and voices, continues after an interruption, checks every byte, and says when
  a pack is ready. Packs can go to the memory card or be imported from a file.
- **Audio check** shows for every voice and sound whether it works. If a voice pack is missing or damaged, the
  phone's own voice takes over, and if there is none, a tone.
- **On-device AI**: llama.cpp for language models and sherpa-onnx for voices and speech recognition.

The question bank, scoring and daily practice come with the next phases. This repository holds rules and code, never
question content: books, PDFs and question banks stay on the user's phone.

## Get the app

Open the newest green run under [Actions](../../actions/workflows/build_android_apk.yml) and download the `.apk` at
the bottom of the page. Test builds are signed with a public debug key and install next to the later real app.

## Build it yourself

You need JDK 17 or newer, git, and the Android SDK (Android Studio brings it).

```
./build_apk.sh            # Windows: build_apk.bat
```

The APK lands in `dist/`. The first build also compiles llama.cpp and takes several minutes. To look at the screens
only, `./build_apk.sh --stub debug` leaves the native AI out. For your own signing key, see
[signing/README.md](signing/README.md).

## Where things are

| Folder | Content |
| --- | --- |
| `app` | The screens and the start of the app |
| `core/native` | C++ bridges to llama.cpp and sherpa-onnx, and thread pinning |
| `core/assets` | Downloading, checking, unpacking and importing packs. The list of packs is `asset_packs.json` |
| `core/audio` | Voices, sound files, calculated tones, and the audio check |
| `core/database` | `device.db`: what is installed on this phone. It is never backed up |
| `scripts` | Checks for CI, the emulator test, and the maker of the tiny test model |
| `docs` | [Where the build brief and the specifications differ](docs/brief-and-specifications.md) |

The code is under the [MIT licence](LICENSE). The APK contains parts under other licences, see [NOTICE.md](NOTICE.md).
