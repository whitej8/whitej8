# Dosed

Android app that reminds someone to take their medicines and checks the handful in their hand is
the right one. A friction step and a correct-pill check, **not proof of ingestion**. Per dose, a
false pass is the worse failure because it is silent; in aggregate, too many false failures kill
the app.

Current version **RC001**.

## Documents

**The code is the source of truth, and it is the only one.** There is no specification. There was
one, and it was deleted on 2026-12-10 along with the README, the build order and two older
handoffs, because multiple sources of truth only ever go out of sync (user). The spec described
what the project was thought to need at the start; testing made it something else.

So this file is the only document, and it holds no behaviour. Reasoning lives in two places:

- **Comments in the code**, which say why and cite the decision and its date. This is the
  project's memory, which makes the comment style below load-bearing rather than a preference.
- **Commit messages**, which carry the why of each change at length. `git log` is the record.

Do not reintroduce a document that restates what the code does. If a decision needs recording,
it goes in the comment next to the thing it governs. The deleted documents are in git history at
`f358ddd` if a past decision ever needs looking up.

## Rules that cause real damage

- **Never build or install without an explicit go-ahead.** The user compiles the issues, we
  discuss, then it gets written.
- **`releaseCandidate` in `app/build.gradle.kts` counts builds that go on the device, not builds.**
  Compiling and running tests never touches it. "Build and push" means a release candidate is
  being made: increment it as part of that work, without being asked again.
- **If asked to push a build whose RC has not been incremented, ask whether to bump it first.**
  Two different APKs answering to one name is the thing this number exists to prevent.
- **`buildCandidate` is retired and frozen at `bc027`.** Never bump it. It survives only because
  `versionCode` must be an integer. It appears nowhere the user can see.
- **Never `fallbackToDestructiveMigration`.** Room is at version 6, schemas are exported to
  `app/schemas/`, and `MigrationTest` guards them. A schema change gets a real migration.
- **Uninstall before installing** for a clean slate. The id is `com.dosed.debug`, not `com.dosed`.

## Working with this user

Short answers, lead with the answer. No em dashes in prose. Never gendered references to the user
or an end user: "you" in UI copy, "they" in comments. State load-bearing assumptions in a line,
then proceed. Batch changes and build once. Expect recommendations to be challenged on the merits,
and answer on the merits.

---

# The codebase

Kotlin, Jetpack Compose, minSdk 29, target 35. About 19,000 lines of main source and 4,700 of
test. **No dependency injection framework.** No Hilt, no Dagger.

## Wiring

`DosedApp` is the service locator: every collaborator is a `by lazy` val on it, reached with
`DosedApp.from(context)`.

```
database  settings  medicines  schedule  photos  notifications
doses     coordinator  home    caregiver  stock  exporter
```

`MainActivity` hosts `DosedNavHost`, which reads routes from `Destinations` (today, menu,
medications, prescriptions, pillBox, setup, import, doseTimes, referencePhotos, organizer,
history, export, home, settings, plus `medicine/{id}` and `dose/{eventId}`).

## Layers

| Package | What lives there |
| --- | --- |
| `domain/` | Pure rules: schedule, dose windows, expectations, import planning, prescription parsing, caregiver wording, CSV. |
| `vision/` | Pure image rules over a `Pixels` buffer: guide geometry, segmentation, oriented boxes, descriptors, matching, size and face checks, capture gates. |
| `data/` | Room database, DAOs, entities, repositories, OCR import, MMS, DataStore settings, photo storage. |
| `ui/` | Compose screens and their view models, plus the two cameras and shared widgets. |
| `alarm/` | Notification channel and posting, `DoseCoordinator.tick()` which opens, re-sounds and closes doses, and the broadcast receivers behind notification actions. |
| `home/` | Deciding whether the phone is at home, used to hold alarms. |
| `work/` | `UpkeepWorker`, the periodic background pass. |

## The rule that keeps it testable

**`domain/` and `vision/` contain zero Android imports.** Verified: 0 of 18 files and 0 of 19.
Everything decidable from values lives there as a plain object and gets a JVM unit test. Android
and Compose code stays thin enough not to need one. There are 35 test files.

When adding logic, put it in `domain/` or `vision/` with a test, and call it from the UI. Do not
put a rule in a composable or a view model where it cannot be tested.

## Testing against real photographs

**There are none in the repository.** The seven `.argb` fixtures and the two tests that read
them, `RealDoseTest` and `RealFrameTest`, were deleted on 2026-12-11 (user). Every one had been
shot before the card guide existed, on a wooden table against a nickel or on leather, so none
showed what the app actually captures now, and thresholds measured against them described a
camera setup that no longer exists.

The method still stands, and the next real frames should come back as fixtures. Make one with
`tools/frame_fixture.py`, put it in `app/src/test/resources/frames/`, and read it through the
real code in a test. That exercises the actual Kotlin on the JVM with no device.

**Do not reimplement the vision rules in another language to measure an image.** A second copy
drifts and then reports on itself. On 2026-12-09 a Python stand-in used principal components where
`OrientedBox` uses a minimum-area rectangle, measured a different shape for the same tablet, and
produced a confident conclusion that was wrong.

## Tracing

`trace()` and `traceWarn()` in `Trace.kt`, one tag: `adb logcat -s Dosed`. Both cameras report
every step with timings. When the log goes quiet, check whether the path simply has no trace calls
before concluding anything is stuck.

## Comment style

Comments explain **why**, not what, and cite the decision: `(user, 2026-12-09)`. Several files
record the failure that produced the current design. Match this. It is the project's memory.

---

# Build, test, run

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'; Set-Location 'C:\Users\Marita\Projects\pillcheck'; .\gradlew.bat testDebugUnitTest --console=plain
```

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'; Set-Location 'C:\Users\Marita\Projects\pillcheck'; .\gradlew.bat assembleDebug --console=plain
```

ABI splits are on, so there is no plain `app-debug.apk`. Install
`app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`.

The phone is a moto G on wireless adb and the port rotates every restart: `adb mdns services`,
then `adb connect 192.168.0.117:PORT`. Ask the user if that fails.

PowerShell **corrupts binary redirection**, so pull files with Bash:
`adb exec-out run-as com.dosed.debug cat files/... > out.jpg`.

Icon badge, if ever needed: `python tools/make_launcher_icons.py RC001`.

## Undecided, and settled against

Decisions the code cannot hold, because they are about what is not built. Recovered from the
deleted spec on 2026-12-10; two of its eight open items turned out to be settled in code already
and are listed below as closed.

Still open:

- **How good the check has to be.** How often it may refuse a correct dose before that is
  unacceptable. Deliberately unanswered until there is a photo corpus to measure against, because
  a number picked in advance would be invented. Which error to prefer is decided; the rate is not.
- **Whether email to a caregiver ever gets built.** Specified, unbuilt. It stays that way at least
  until the app goes beyond the first household.
- **Whether the running-out text goes to the caregiver by default.** Currently on.
- **Whether override photographs belong in the export.** Currently out, on the grounds that a
  doctor wants the log.
- **Signing.** The release build is unsigned and there is no keystore. `*.jks` and `*.keystore`
  are gitignored, so one can be made without risk of committing it.

Settled, do not reopen. Each was tried or proposed and rejected:

- Sourcing published pill images instead of the user's own photographs.
- A per-line checkbox approval before import. Everything imports, then gets edited.
- Setup as separate navigation destinations. It is one self-contained wizard.
- A 30 minute alarm repeat. It is 10.
- "Pill Check" as the name. It is Dosed.
- Approximation. The check is expected to be correct, not close.
- Counting the pills in the photograph as part of the verdict. Everything expected matched means
  done; anything else means something is wrong.
- Two phones, a watcher role, a cloud relay. One phone, and a caregiver with a phone number.
- A fixed hour for the automatic dose split to anchor to. `EvenSplit` takes the anchor as a
  parameter, from a time someone actually chose.
- A fixed gap below which a crowded dose time is warned about. `ScheduleWarning.crowding` derives
  it from the window, warns, and allows it anyway.
- A second opinion over an API. Never built, and the app holds no `INTERNET` permission.


---

# Where it stands

RC001 is clean-installed on the phone with no data at all: no medicines, no reference photographs,
no alarms. Setup starts from zero.

The original full-resolution photographs are **outside the repo**, in `../pillcheck-photos`,
with a README naming each one. They were recovered from a temporary scratchpad on 2026-12-10 and
are not backed up. They are kept as history rather than as a corpus: every one predates the card
guide, which is why their derivatives were deleted from the suite on 2026-12-11. The only
photograph of a real dose in a hand is among them.

Two things are unproven rather than unbuilt. **A dose check has never produced a verdict on any
build.** And `pill_embedder.tflite` has never shipped, so there is no `assets/` directory,
`embedderAvailable` is hard-coded `false` at its only call site, and the fallback matcher is the
only path that has ever run. The screen says so.
