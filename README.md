# Psychotez

An Android app for practising psychometric tests, assessments and interviews, in Indonesian and English. It works
offline and is tuned for the POCO M4 Pro 4G. In the code it still has its first name, AssessForge Pro Edge: the
application ID stays `com.assessforge.proedge`, so that an update keeps your data.

It has nine parts: the foundation, the question library, the practice packs, the daily plan, the personality tests,
the interviews, the help from AI models, the widgets with the look back, and backup, privacy and access settings:

- **Today** makes a plan of 10, 30 or 60 minutes that adapts to the answers: new kinds of questions with a solved
  example, questions at the right level, reviews just before they are forgotten, speed drills and short tests. A streak
  with rest days and freezes counts the days, and a plan for a real test shows the latest time to start it.
- **Results** shows each ability with its range on a scale of this app, measured by short Checks, the state of every
  kind of question, and how well the predictions of the app hold. Every session ends with what to improve next, a chart
  of the time for each question, the kinds of questions compared, and the sessions before it. All of them can be opened
  again, with a button to practise the wrong ones once more. Trends over 7, 30 and 90 days are charts and tables. Your
  own tricks go into a notebook.
- **Widgets** in three sizes show the days in a row, today's ring and the minutes of the week, and start a session with
  one tap. They never show a result, a company or the name of a test.
- **Your data** stays on the phone. One file holds your answers, results and plans, and brings them to another phone
  without losing or doubling a day. Every result can be saved as JSON, as a table, or as a page to print. Each kind of
  data has its own button to delete it. There is no account, no advertising and no usage statistics.
- **Access**: text in any size of the phone, letters that are easier to tell apart, a black background, calm and focus
  mode, a layout for the left hand, and more time in tests with a clock. Every drag also works with taps, and every
  colour has a sign.
- **Library** turns PDF question books that you own into questions to practise: it reads the text, the tables and the
  drawings, checks the answer keys, and finds repeats. Scanned books become searchable, and questions of your own come
  in from an Excel file, or with pictures and whole tests from a [question file](docs/question-file.md). One ZIP can
  bring all of them at once, also their texts in the other language, so that questions follow the language of the app.
  40 demo questions are already there.
- **Practice** runs timed packs in the formats of well-known tests, as a simulation or as training: numerical, verbal
  and logical questions, folded paper and turned shapes, a tap grid, number sheets, an email inbox, 16 short games,
  SQL and JavaScript tasks that run on the phone, and application forms. Most questions are made by rules in this
  repository; the rest come from your own library. Every pack can be copied and changed.
- **Personality** scores ten questionnaires from a workbook that you own, compares 30 career fields with what you said
  and what you can do, and practises two formats of statements. It never says how to answer.
- **Interviews** film answers to questions with a time limit, as one-way interviews do, or ask aloud and listen. Then
  they show facts to work with: pauses, filler words, pace, loudness and the text of the answer, all worked out on the
  phone. There is a mirror, a check of camera, light and sound, and six drawn scenes from work. Nobody is judged by
  face or voice, and no recording ever leaves the phone.
- **Help from AI models** explains a wrong answer, says a question in easier words, asks one more question in an
  interview and comments on an answer. The model runs on the phone, on a computer in your own network, or at Claude or
  Gemini with your own key, and you choose the place for each kind of task. It never changes a score, never sees
  personality answers and is silent during a test. Plain code checks each text before it is shown. The app is complete
  without any model.
- **Asset Studio** downloads AI models and voices, continues after an interruption, checks every byte, and says when
  a pack is ready. Packs can go to the memory card or be imported from a file.
- **Audio check** shows for every voice and sound whether it works. If a voice pack is missing or damaged, the
  phone's own voice takes over, and if there is none, a tone.
- **On-device AI**: llama.cpp for language models and sherpa-onnx for voices and speech recognition.

This repository holds rules and code, never the content of a book: PDFs and question banks stay on the user's phone. The
demo questions and all questions in the tests were written for this project.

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
| `app` | The start of the app, its four tabs, and the tests that use the whole app |
| `feature/today`, `feature/results` | The daily plan, the calendar, settings of the training and a test plan; abilities, Checks, history |
| `feature/library` | Adding files, question banks, review, search |
| `feature/practice` | Packs, the screen that runs questions, results, application forms |
| `feature/spatial`, `feature/games` | Boards for shapes and logic, short games, number sheets |
| `feature/personality` | Ten questionnaires with their results, career fields, two formats to practise |
| `feature/interview` | Camera studio, voice interview, recordings with their text and facts, scenes |
| `feature/assistant` | The pages for models, keys and costs, and the button that asks a model |
| `feature/widget` | Three widgets for the home screen, and the small file they read |
| `feature/settings` | Backup, deleting, privacy, licences, access settings, and what is saved as a file |
| `feature/tapgrid`, `feature/etray`, `feature/code` | Tap grid, email inbox, SQL and JavaScript |
| `core/session` | Starting, saving and ending a run. Packs, dialogues, code tasks and forms are JSON files in its assets |
| `core/engine` | What the plan of a day needs from the databases, the log of all answers, and the reminder. The numbers behind it are in `core/rules`, in `engine/params-1.json` |
| `core/rules` | Everything that can be calculated without Android: how a page becomes a question, how an answer is scored |
| `core/importer` | Running an import: pages in, checked questions out |
| `core/ui` | Colours, common parts of screens, and one way to answer for each kind of question |
| `core/native` | C++ bridges to llama.cpp, sherpa-onnx and PDFium, and thread pinning |
| `core/assets` | Downloading, checking, unpacking and importing packs. The list of packs is `asset_packs.json` |
| `core/media` | The camera, the microphone, recorded files, and turning speech into text |
| `core/ai` | The way to a model on the phone, at home or in the cloud, the safe for keys, and the spoken interview with Gemini. What is asked and how an answer is checked is in `core/rules` |
| `core/audio` | Voices, sound files, calculated tones, and the audio check |
| `core/backup` | Writing and reading a backup file, results as files, deleting data, and the text after a crash |
| `core/database` | `device.db`: what is installed on this phone. `content.db`: the questions. `progress.db`: what the user answered. The first two are never backed up |
| `scripts` | Checks for CI, the emulator test, the recorder of the start-up code, and the maker of the tiny test model |
| `docs` | [Where the build brief and the specifications differ](docs/brief-and-specifications.md), and [what to do before a release](docs/release.md) |

The code is under the [MIT licence](LICENSE). The APK contains parts under other licences, see [NOTICE.md](NOTICE.md).
