# Dosed

Android app that reminds someone to take their medicines and checks the handful is right.

Current version **RC001**. Last updated 2026-12-10.

## Document precedence

1. **`SPEC.md` is the single source of truth for behaviour.** Every decision and its reasoning.
2. **`BUILD.md`** is the work order: what to build next, what is blocking, what counts as done.
   It states no requirements, only pointers into SPEC.md. If the two disagree, SPEC.md wins and
   BUILD.md has a defect.
3. **This file** is current state and standing rules. It states no behaviour either.

`README.md`, `HANDOFF.md` and `SPEC-MODIFICATIONS.md` are **superseded** and each says so at the
top. Read them for history only. Three simultaneously authoritative documents is why this project
was restarted once already. Do not recreate that: if something here goes out of date, fix it here.

---

## Rules that cause real damage if forgotten

- **Never build, install, or change a version without an explicit go-ahead.** The user compiles
  the issues, we discuss the solution, then it gets written. This is their stated process.
- **`releaseCandidate = "RC001"` in `app/build.gradle.kts` is the version, and it is a *release*
  counter.** It does not move with a build. Only the user moves it, and only when they say a
  release is being made.
- **`buildCandidate = "bc027"` is frozen. Do not bump it.** It exists only because `versionCode`
  must be an integer and Android refuses a lower one over a higher one. Nothing the user sees
  mentions it. The old rule of a new `bc` number per push is dead (user, 2026-12-09).
- **Never `fallbackToDestructiveMigration`.** After the first real install a schema change gets a
  real migration, verified by staging the old version and confirming the rows survived.
- **Uninstall before installing** when a clean slate is wanted. Installing over the top keeps
  stale data and permissions. The id is `com.dosed.debug`, not `com.dosed`, or it fails.

## How this user works

- Keep answers short and lead with the answer. Do not explain at length what they did not ask.
- **No em dashes** in prose written for them. US spellings in prose; the codebase has its own
  identifiers.
- Never gendered references to the user or to an end user: "you" in UI copy, "they" in comments.
- State load-bearing assumptions in a line or two, then proceed. Do not bake in silent ones.
- Batch changes and build once, rather than building per change.
- They will challenge a recommendation on the merits. Answer on the merits, including when the
  honest answer is that earlier advice was wrong. Verify against the code or the device before
  asserting; measurement has repeatedly overturned confident reasoning on this project.

## What the app is for

A friction step and a correct-pill check, **not proof of ingestion**. Per dose, a false pass is
the worse failure: it is silent and unrecoverable. In aggregate, too many false failures kill the
app. The acceptable rate is undecided until there is a photo corpus. See `SPEC.md`.

---

## Current state

**RC001 is clean-installed on the phone** (moto G, serial `ZT422CLG9F`), 2026-12-09 20:33.
Uninstalled first, so there is nothing on it: no medicines, no references, no alarms, no settings.
Setup starts from zero.

Branch `claude/implement-sksfxh`, last commit `4537d16`.

**Everything since that commit is uncommitted**, including every change in the build now on the
phone: the bubble level (`vision/Level.kt`, `ui/camera/LevelBubble.kt`, `LevelTest.kt`, all new),
the alarm hush and reference-decoding fix in `ui/dose/DoseViewModel.kt`, lay-flat wording in the
reference walkthrough, and the RC001 label, icons and `tools/make_launcher_icons.py`. Full suite
passes: 296 tests, 3 skipped. Commit it before starting anything new.

### Build, install, connect

The wireless debugging port rotates every restart. Ask the user, or `adb mdns services`, then
`adb connect 192.168.0.117:PORT`.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'; Set-Location 'C:\Users\Marita\Projects\pillcheck'; .\gradlew.bat assembleDebug --console=plain
```

ABI splits are on, so there is no plain `app-debug.apk`; install
`app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`. Gradle needs PowerShell with `JAVA_HOME`
set. PowerShell **corrupts binary redirection**, so pull files with Bash:
`adb exec-out run-as com.dosed.debug cat files/... > out.jpg`.

If the badge needs redrawing: `python tools/make_launcher_icons.py RC001`.

`adb logcat -s Dosed` is the one filter for both cameras. When the log goes quiet, check whether
the code path simply has no trace calls before concluding anything is stuck.

**To test the vision code against a real photograph, convert it to an `.argb` fixture and extend
`RealDoseTest.kt`.** That runs the actual Kotlin on the JVM with no device. Do not reimplement the
rules in another language to measure an image: a second copy drifts from the first and then
reports on itself. That happened on 2026-12-09, where a Python stand-in used principal components
where `OrientedBox` uses a minimum-area rectangle, measured a different shape for the same tablet,
and produced a confident conclusion that was wrong (user, 2026-12-10).

---

## Where the vision work stands

**Working.** The guide-and-card approach is proven on real photographs: the card fills a drawn
box, which fixes millimetres per pixel before any pixel is examined. The fit gate no longer fires
on empty textured surfaces. Photographs are turned upright from their EXIF tag before measurement,
which was the bug that stopped the walkthrough finishing at all. References are saved as the pill
alone, cut from the original at full resolution.

**The open problem is tilt.** Measured on the user's own dose photograph, 2026-12-09:

- A pill in a cupped hand is tilted, and tilt compresses one axis by `cos(angle)`.
- Reference tablets flat on fabric measured aspect 0.70 and 0.76; the same-family triangles in the
  hand measured 0.91 and 0.90. **36 degrees of tilt reconciles those exactly.**
- The two triangles in the hand differ 11% in length, and **26 degrees of tilt accounts for all of
  it**. Two strengths of one tablet also differ by about 11%, so the noise is larger than the
  signal the size check depends on.
- Colour does not survive a change of light either: the same white tablet read neutral on fabric
  (Lab a=0.4, b=2.0) and cyan in the hand (a=-8, b=-7), about 14 apart, the same distance the app
  uses to decide a pixel is a pill rather than the table.

**The agreed direction is prevention, not compensation:** ask for the pills flat. At 15 degrees
the error is 3%, at 10 degrees 1.5%, both under the 11% that matters. A card at dose time was
considered and rejected as too cumbersome. The bubble level shows the phone's half of the
geometry, and only means anything because the pills are asked to lie flat too.

**Still to do:** the level and the lay-flat prompt are on the **reference** camera only. The dose
camera has neither. That was deliberate, to prove the reference path first.

Worth keeping if numeric matching is revisited: the reference stores the pill's true outline, so
for each candidate you can solve for the compression that best maps that outline onto the observed
blob. The compression is the tilt, the residual is the match score, and an implausible tilt is
evidence against the candidate.

**The embedder has never shipped.** `SPEC.md` calls `pill_embedder.tflite` required for any build
that goes on a phone. The MediaPipe dependency is declared and never imported, there is no
`assets` directory, and `embedderAvailable` is hard-coded `false` at the only call site. Every
build ever tested ran the fallback. The spec says the embedding carries most of the matching
distance; that looks weak here, because colour and gross shape already separate this user's doses,
and the only extra signal for two same-coloured same-shaped tablets is the imprint, which the spec
itself says is too small to read. The argument that survives is robustness to white balance, not
discrimination. It does not fix tilt, and tilt is what is broken.

**A dose check has never produced a verdict on any build.** The one attempt, 2026-12-09 20:01,
hung for minutes because `enrolledSet()` decoded every reference at full resolution on every
shutter press, and four stored references were uncropped 4096x3072 frames costing 50 MB each. That
is fixed and those references are gone with the clean install. The first real verdict is new
ground.

---

## Open questions for the user

1. Does the size check still need to separate two strengths of one drug? They have said medicines
   are made visually distinct on purpose, but `SPEC.md` records them saying on 2026-12-04 that a
   10 mg and a 20 mg of the same drug are routinely identical but for size. Both can be true, and
   the answer sets how tight the tolerance must be. Supplements are explicitly deferred.
2. Does the dose camera get the lay-flat prompt and the bubble, once the reference path proves out?
3. Does the embedder get added at all, given the above?

`SPEC.md` section 20 and `BUILD.md` list the rest. Raise anything missing rather than choosing.
