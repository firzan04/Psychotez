# Psychotez

An Android app for practising psychometric tests, assessments and interviews, in Indonesian and English. It works
offline and is tuned for the POCO M4 Pro 4G. The app is called **AssessForge Pro Edge**.

These are phases 1 and 2 of 9, the foundation and the question library:

- **Library** turns PDF question books that you own into questions to practise: it reads the text, the tables and the
  drawings, checks the answer keys, and finds repeats. Scanned books become searchable, and questions of your own come
  in from an Excel file. 40 demo questions are already there.
- **Asset Studio** downloads AI models and voices, continues after an interruption, checks every byte, and says when
  a pack is ready. Packs can go to the memory card or be imported from a file.
- **Audio check** shows for every voice and sound whether it works. If a voice pack is missing or damaged, the
  phone's own voice takes over, and if there is none, a tone.
- **On-device AI**: llama.cpp for language models and sherpa-onnx for voices and speech recognition.

Test sessions, scoring and daily practice come with the next phases. This repository holds rules and code, never the
content of a book: PDFs and question banks stay on the user's phone. The demo questions and all questions in the tests
were written for this project.

## Get the app

Open the newest green run under [Actions](../../actions/workflows/build_android_apk.yml) and download the `.apk` at
the bottom of the page. Test builds are signed with a public debug key and install next to the later real app.

## Build it yourself

You need JDK 17 or newer (21 to run the tests of the app on the computer), git, and the Android SDK (Android Studio brings it).

```
./build_apk.sh            # Windows: build_apk.bat
```

The APK lands in `dist/`. The first build also compiles llama.cpp and takes several minutes. To look at the screens
only, `./build_apk.sh --stub debug` leaves the native AI out. For your own signing key, see
[signing/README.md](signing/README.md).

## Where things are

| Folder | Content |
| --- | --- |
| `app` | The start of the app, its home screen, and the tests that use the whole app |
| `feature/library` | Adding files, question banks, review, search |
| `feature/practice` | Answering questions |
| `core/rules` | Everything that can be calculated without Android: how a page becomes a question, how an answer is scored |
| `core/importer` | Running an import: pages in, checked questions out |
| `core/ui` | Colours, common parts of screens, and one way to answer for each kind of question |
| `core/native` | C++ bridges to llama.cpp, sherpa-onnx and PDFium, and thread pinning |
| `core/assets` | Downloading, checking, unpacking and importing packs. The list of packs is `asset_packs.json` |
| `core/audio` | Voices, sound files, calculated tones, and the audio check |
| `core/database` | `device.db`: what is installed on this phone. `content.db`: the questions. Neither is ever backed up |
| `scripts` | Checks for CI, the emulator test, and the maker of the tiny test model |
| `docs` | [Where the build brief and the specifications differ](docs/brief-and-specifications.md) |

The code is under the [MIT licence](LICENSE). The APK contains parts under other licences, see [NOTICE.md](NOTICE.md).
