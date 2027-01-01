# Before a release

Everything here needs a person. What a computer can check runs on GitHub with every push.

## Checklist

- [ ] The newest run on `main` is green, and its summary says "Signed with: release key".
- [ ] The table below was gone through on the POCO M4 Pro 4G, in both languages.
- [ ] The new version was installed over the last one, and the history is still there.
- [ ] A backup file was opened on a second phone or an emulator.
- [ ] One hour of use without a cloud model, with a network monitor: only downloads of packs appear.
- [ ] A search of the APK and the repository for your own private terms (a list in `private/`, which git ignores) finds nothing.
- [ ] "About this app" opens the exact version of the source. The APK is offered under the GPL-3.0, see [NOTICE.md](../NOTICE.md).
- [ ] A person who grew up with Indonesian has read the Indonesian texts once. Nobody has done that yet.
- [ ] The SHA-256 of the APK stands on the release page. The summary of the run shows it.

## The twenty checks of the brief

"Computer" names the test that runs by itself. "By hand" is what only the real phone can show.

| | What has to happen | Computer | By hand |
| --- | --- | --- | --- |
| T01 | A download without a length goes on after the app went to the background, and ends with one notification | `PhoneTest.downloadWithoutSizePassesTheEndAndTellsTheUser` | With Xiaomi's battery saver on |
| T02 | A damaged archive or too little space: one clear message, one button that helps | `PhoneTest.wrongFileIsRefusedAndRetryCleanWorks` | |
| T03 | No voice pack: the phone's voice, then text and tones, and the audio check names the file | `PhoneTest.brokenVoiceFallsBackAndIsNamed` | |
| T04 | The first sound after silence is kept, and a pause for thought does not end a turn | `InterviewTest.theFirstSoundIsKept`, `aPauseForThoughtDoesNotEndATurn` | In a room with a fan |
| T05 | A cloud model without a key: a lock, the note about costs, and the model on the phone goes on | `AssistantScreensTest` | |
| T06 | A film of an interview plays, with its marks for face and leaving the app | `PhoneTest.aFilmHoldsPictureAndSound`, smoke test | Three minutes at 720p, and warm after the third |
| T07 | Another language in the middle of a question: words change at once, clock and answer stay. Locked in Simulation | Smoke test, outside a question | Yes |
| T08 | The key of 60 cells is calculated in less than 10 ms | `MakersTest.taps` | |
| T09 | Turned and mirrored shapes are told apart, and all holes are in the right places | `ScreenRulesTest.paper`, `nets` | Turning a cube with a finger |
| T10 | Doubtful printed keys show both values | `ScoringTest.theUserCanNameTheRightAnswer` | With your own books |
| T11 | 10 right, 4 wrong and 3 empty give 6, and the first page explains guessing | `RunTest.pointsWithAndWithoutThePenalty` | |
| T12 | One clock for each question: at zero a chosen answer counts, an empty one is wrong, and there is no way back | `RunTest.oneClockPerQuestionReachesZero` | |
| T13 | Each part has its own clock, and a closed part stays closed | `RunTest.aSectionLocksAtZero` | |
| T14 | A fourth card in a full column is refused | `PersonalityScreensTest.cardsOnTheBoard` | Dragging with one thumb |
| T15 | Games about behaviour give facts and no score, and say that there is no pause | `PracticeScreensTest.games` | |
| T16 | A light day at 23:50 counts once, and free practice stays open | `CoachTest`, `midnight and a wrong clock` | |
| T17 | The widgets follow a session and a new day | `WidgetUseTest`, `WidgetTest` | On MIUI's home screen, after a restart |
| T18 | Runs of one pack are numbered, and no key is in a backup | `RunFilesTest.everyRunHasItsOwnFiles`, `BackupTest.nothingPrivateGoesAlongUnasked` | |
| T19 | The type test and the theory of types are two tabs, and the second says that nothing was measured | `PersonalityScreensTest.situationsTypesAndComparison` | |
| T20 | No private data and no secret in the code, the log or the APK | `scripts/guard.py`, also on the finished APK | |

## Speed on the POCO

None of these numbers has been measured on this phone yet. Use a release build, close other apps, and write the median of
ten tries into the last column.

| What | Target | How | Measured |
| --- | --- | --- | --- |
| Cold start until Today can be used | 1.5 s | `adb shell am start -W -S com.assessforge.proedge/.MainActivity`, the line `TotalTime` | |
| Frames that come too late, in scrolling and games | 5% | `adb shell dumpsys gfxinfo com.assessforge.proedge` after use, the line `Janky frames` | |
| Saving one answer | 50 ms | | |
| Working out everything again from 20,000 answers | 10 s | "Backup file", bring back a large file | |
| Memory without a model, with a model, while filming | 450 MB, 2.2 GB, 600 MB | `adb shell dumpsys meminfo com.assessforge.proedge`, the line `TOTAL RSS` | |
| Three hours without video | No restart, no heat warning | By hand | |

The app can bring a list of the code that it needs at its start, so that Android prepares it during the installation.
`scripts/record_profile.sh` records this list on an emulator and writes it to `app/src/main/baseline-prof.txt`. As long as
that file is not there, only the lists of the libraries are used. Record it after large changes of the first pages or of
the screen with questions.

## Installing outside the Play Store

Google now checks who made an app before a phone installs it. Indonesia is one of the first countries, and other
countries follow in 2027. The dates and exceptions change, so read
[Google's page](https://developer.android.com/developer-verification) before you give the APK to somebody. As of
January 2027, three ways stay open:

1. A free [account for small groups](https://developer.android.com/developer-verification/guides/limited-distribution),
   for up to 50 devices.
2. `adb install` over USB needs no check.
3. A setting on the phone, switched on once, with a waiting time of one day.

Register only `com.assessforge.proedge`, signed with the release key. The debug key is public, so never register
`com.assessforge.proedge.debug`.

## From the test build to the signed app

Both can be installed beside each other, and neither can read the files of the other.

1. In the test build, open More, "Backup file", and save a file. Tick both boxes if you want everything.
2. Install the signed app, open "Backup file" there, and choose the file.
3. Add your PDF books again. Your own keys and decisions about questions come back with them.
4. Compare the days in a row and the number of answers. Then remove the test build.
