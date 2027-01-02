# Where the build brief and the specifications differ

The build brief describes the whole app in one document. Later specifications (question database, adaptive
practice, interactive screens, personality instruments, and a full plan that joins them) go deeper and sometimes
decide differently. Every phase follows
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
| Theme | Black background | Light and dark colours | Both: light by day, black at night, with the colours of the specification. Phase 2 brought them into `core/ui` |

## Decided in phase 1, brief unclear or outdated

| Topic | Brief | In the code |
| --- | --- | --- |
| sherpa-onnx version | Not given | 1.13.8. Version 2 dropped espeak-ng, and without it the Indonesian and British voices cannot read text |
| Boot permission | Listed | Declared. Downloads restart through WorkManager, because Android 15 forbids starting a download service at boot |
| `FAILED_DISK_SPACE` | Delete the partial file | Kept, so that a finished download of 1 GB is not lost when there is no room to unpack it |
| FFmpeg for sound files | "Software extension fallback" | Android's own decoders with fallback between them. The FFmpeg extension has to be built separately and is not needed for the usual formats |
| Australian voice | Part of the voice pack | No free offline voice was found. The phone's own Australian voice is used |
| Video coaching pack | Sample videos | No source with a free licence is known. Asset Studio has a category for it, without content |

## Decided in phase 2

| Topic | Specifications | In the code |
| --- | --- | --- |
| Repeats in the 51-family bank | 6,464 different questions | 6,457. Seven more pairs have the same words, the same options in another order, and the same answer |
| Pages of an import | Kept as packed blocks in `import_page`, so that a stopped import goes on | Not kept. The biggest bank is read in a few seconds, so a stopped import starts over and changes nothing it has saved. Books to search in do go on where they stopped |
| Reading models for scans | A small pack to download | Inside the APK, 5 MB, so that the first scanned book works without internet |
| Page that counts as a scan | Almost no text and one picture over 60%, later 25%, of the page | 25% |
| Text recognition | ML Kit, later Tesseract | Tesseract. It is free software, and the APK is under the GPL |
| Instruction and hint of a section | Stored | The instruction stands above each question. The hint tells how to solve it, so it appears after the answer |
| Table with more than 20,000 rows | Refused | Refused before the first row is saved |

## Decided in phase 3

| Topic | Specifications | In the code |
| --- | --- | --- |
| Quick triage and the diary task | Message and entry texts from a book | Texts written for this app, because the repository is public. The rules are the same |
| Turned shapes, easy levels | 15 wrong shapes at random angles | Every angle comes once before one comes again, so that the sheet is not full of copies |
| Tables behind tabs, numerical | Questions of the library | Made by rules, so the pack works without a book |
| Numbers of a pack | Fixed | Every pack names its source and the day it was checked, and says when the numbers come from somebody else than the publisher |
| Saved application forms | "Unless they save it" | One form for each system, in the app's own folder. They are not in the backup |
| Largest letters | Everything grows | Tab names, the line above the tap grid and the steps of folded paper stop at 130%, so that the work stays on the screen |
| Vibration on every tap of the grid | A setting | Comes with the access settings of phase 9 |

## Decided in phase 4

| Topic | Brief or specifications | In the code |
| --- | --- | --- |
| Start of a practice day | 00:00 WIB, 03:00 local time | 00:00 WIB. Today shows when that is on the phone's own clock |
| Length of the three daily levels | 5 to 10, 30 and 60 minutes; 10, 25 and 45 minutes | 10, 30 and 60 minutes, as in the specification of adaptive practice |
| Comparing with others | Percentiles | Never a percentile, because there is no norm group. Abilities have a scale of their own with a range |
| Packs and abilities | Every answer counts | Answers in a pack count for the day and the streak, and never for an ability. Packs are often repeated, and a known question measures nothing |
| A solved example | Shown | Also written to the log, so that the same question is not asked soon after |
| An open tab | Every tab keeps its place | Practise, Results and More do. Today always opens on the plan |
| Kinds of question in the log file | Everything | Numbers and question codes only, never the text of a question |
| Test layout | The parts of one invitation | Example layouts to start from, and everything in them can be changed |
| Days before a test | A readiness check | Came with phase 6 |
| Questions about personality in the daily plan | Not practised | Left out. They come with phase 5 as a place of their own |

## Decided in phase 5

| Topic | Specifications | In the code |
| --- | --- | --- |
| Questions of the ten questionnaires | Imported from the book | The same. The app holds only keys and positions, as letters and numbers, and its own names for scales. Without the book the questionnaires stay closed |
| Statements for the two formats | From the book files | From the book when it is there. Otherwise 104 statements and 30 blocks written for this app, so that the format can be practised by anybody |
| Practice pack "Personality, 104 statements" of phase 3 | A pack | Now the format practice, which can switch between six and five options and shows what the way of answering looked like |
| Cards of the strengths sort | Saved when placed | Cards that are only in a pile are saved too, so a closed app loses nothing |
| Notice under the career fields | Always in sight | A bar at the lower edge. With very large letters it would cover the screen, so it then follows the first card |
| Employers and the short text of every field in the source | Listed | Left out, because they are text of the book |
| Comparison above a result | One sentence for all | The judgement test counts right answers, so its sentence says that |

## Decided in phase 6

| Topic | Specifications | In the code |
| --- | --- | --- |
| Which speech model this phone can run | A sample of ten seconds after the download | Measured with the user's own first answer, and shown from then on. The small Whisper model is used only when it needs at most one second for a second of speech |
| Words of the field of work, such as names of machines | Given to the live recogniser | The recogniser takes no such list without its table of word pieces. Words that the user corrects become rules for the next texts, 200 at most |
| Formats of interviews | Copies, as many as wanted | One own version of each format, and a button back to the original |
| Without the small pack that finds speech | Needs the pack | Loudness decides then, so pauses and time are there from the first day. So the voice interview also works without any pack |
| Voice of the interviewer | The neural voice | The same, and the phone's own voice while the camera films or a text is written, because one large model at a time is the rule |
| Questions in the video studio | Read aloud or shown | Shown as text. The voice interview reads them aloud |
| Another app holds the camera | Its name | Android does not tell which one, and the screen says so |
| Files of the voice interview | Not named | WAV, which a closed app cannot leave half written |
| Check before a test | On the last day | Also when the plan for the test has no parts yet |

## Decided in phase 7

| Topic | Specifications | In the code |
| --- | --- | --- |
| API key storage | `EncryptedSharedPreferences` in the brief, one small encrypted file later | A file per key in `noBackupFilesDir`, locked with AES-GCM by a key that never leaves the Android Keystore. The library of the brief is deprecated |
| Format for the small model on the phone | JSON with one-letter names | Plain lines with fixed beginnings, which the grammar writes. In tests with both Qwen3.5 models, JSON fields stayed empty or held only a comma. Larger models at home and in the cloud still answer in JSON |
| What the small model is asked for | Also the rule behind a question, the kind of mistake, and what to practise | Steps, why the key is right, and why the answer is wrong. For the other three it guessed |
| Ratings by the small model | Five marks with quotes that it copies | It names the number of a sentence and says "clear", "partly" or "none". The app turns that into marks, and the quote is the sentence itself, so it cannot be invented |
| Recommended model | 2B for phones with 8 GB, 0.8B for 6 GB | 2B from 6 GB on. It explained most of 48 test questions well and sorted all five pairs of the rater check, the 0.8B did neither. The 0.8B stays in the list for phones with less memory |
| More checks of a text | Five | Also: calculations in the text are worked out again, the text has to arrive at the number of the key, and an easy version may neither lose nor add a number, nor repeat the question |
| A question after an interview answer | No limits on its content | Questions about family, health, religion, origin and politics are not shown |
| Cognitive Abilities 1 | Its content never leaves the phone | Questions of this file are never offered to a computer at home or to a cloud model |
| Saved texts and costs | Not placed | In `device.db`, which no backup holds |

## Decided in phase 8

| Topic | Specifications | In the code |
| --- | --- | --- |
| Start of a day on the widgets | 03:00, with the worker at 03:05 | Midnight in Jakarta, with the worker five minutes later. This is the day of the daily plan, so that the widget and the app never disagree |
| Goal on the widgets | Credit of the day | Minutes and the ring. The small widget has no number for the goal, because the tiers can change during the day |
| Buttons of the widgets | A running session stays and nothing changes | The same. A page with unsaved text stays open too. "Practise more" opens the Practise tab while the plan is open, and asks for more work after it is done |
| Xiaomi's permission for the home screen | Recognised, and steps are shown if it is missing | It can only be read with methods that Android does not offer. So the three steps always appear after a tap on "Add the widget" |
| Old data | "Open to update" | Also when the clock was set back, or when the file cannot be read |
| Kinds of mistakes found by code | Twelve | Ten. Imported tables do not say which row a question is about, and no generator builds a converse on purpose, so "wrong row or year" and "if-then turned around" are chosen by the user or suggested by a model |
| Letters of the smallest widgets at 200% | Hidden in a fixed order | Measured with the letters of the phone first, then the longest version that fits is shown. The number of days is the last thing to go |

## Decided in phase 9

| Topic | Specifications | In the code |
| --- | --- | --- |
| Words that the user corrected in transcripts | A rule in `user_decision` | A table of its own, `interview_word`, since phase 6. It is in the backup, too |
| Decisions about questions | The user's key, a confirmed key, a retired question, an own question | Also: "these two look alike but are not the same". Otherwise the app would ask again after every import |
| Restoring a row that both phones have | The local row stays, except decisions and settings | The newer one also wins for notes and for own packs, which people change on purpose |
| Runs that are not finished | Not placed | Stay out of the file. They can only go on where they began |
| Numbers that the app can work out | Not placed | Stay out of the file and are worked out again after a restore, with progress shown |
| Pages "Your data" and "Privacy" | Six kinds of data | Also application forms, and the text that is saved after a crash |
| Saving one result as a file | Every run | Every run of a pack. A daily plan, a Check and the personality tests have no such file |
| Left-handed | The buttons of two-sided games change sides | The game with arrows keeps its sides, because there the side is the answer |
| Focus mode | On in Simulation, hides streak, tips and badges | The same, and the switch turns it on everywhere else, too |
| Calm mode | On when the phone asks for it | It follows the phone until the user chooses. The choice then stays |
| `StrictMode` | A crash in test builds | Test builds write it to the log, and the tests on a phone fail. Only the app's own code counts, because Android and its libraries also read files on the main thread, and nobody could use a test build that stops for that |
| Deleting data | The rows | Also the free space inside the database file, which would still hold the old words |
| Files that the importer does not know | Searched as a book | Also question files: ready-made questions, pictures and tests in one file, see [question-file.md](question-file.md). They keep all their questions in a bank of their own, because their tests need them all |
| Baseline profile | The Macrobenchmark library | Recorded on an Android emulator by `scripts/record_profile.sh`, without one more module. Not recorded yet |
