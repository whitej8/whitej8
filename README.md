# Pill Check

One Android app on two phones. She photographs each dose in her palm, her phone checks the pills
on-device, and both phones alert if a dose runs past the alert delay or the pills don't match.

Built from `Pill Check: Android App Spec` (12 Nov 2026). This README says what is implemented,
what the design decisions were, where the code deviates from the spec and why, and what is left.

---

## The two invariants

Everything else is detail. These two are the design:

1. **Only a pill photo clears a dose.** `Delay` and `Take at home` move when the alarm next
   sounds; neither closes the dose. The single code path that closes one is
   `DoseCoordinator.clearWithPhoto`.
2. **The watcher phone never waits for the patient phone to report "late".** Both phones hold the
   schedule and run their own exact alarm, so a dead, off or offline phone on her side still
   produces his alert. See `DoseCoordinator.rescheduleAll` and `onWatcherCheck`.

A third, which is a privacy invariant rather than a timing one:

3. **Photos never leave her phone.** The relay payload is allow-listed in one place
   (`RelayPayloads`), the Firestore rules reject the forbidden field names a second time, and
   `RelayPayloadsTest` fails the build if a new field ever slips into it.

---

## Running it

```bash
./gradlew assembleDebug          # APK, no Firebase needed
./gradlew testDebugUnitTest      # logic tests
./gradlew installDebug
```

Sideloaded only — no Play Store listing, which is what lets it use `USE_EXACT_ALARM` on install
and skip health-app review. Min SDK 29, target 35.

### Without Firebase

The app builds and runs with no `google-services.json`. `BuildConfig.RELAY_CONFIGURED` is false,
`AppGraph` wires `NoOpRelay`, and the patient side works completely: schedule, reminders, camera,
on-device check, dose log, home detection. Pairing reports that there is no relay. Only the
watcher phone's alerts need it.

### With Firebase (for the watcher phone's alerts)

1. Create a Firebase project, add an Android app with application id `com.pillcheck`
   (and `com.pillcheck.debug` for debug builds).
2. Enable **Anonymous** sign-in under Authentication.
3. Create Firestore in production mode and deploy the rules:
   `npx firebase deploy --only firestore:rules`
4. Drop `google-services.json` into `app/`. It is gitignored.
5. Optional: `cd functions && npm install && npx firebase deploy --only functions` pushes each
   logged dose to the watcher phone so its cache is already warm. This needs the Blaze plan, and
   **nothing depends on it** — without it the watcher's alarm reads its cache, queries Firestore
   once, then alerts.

Free tier is enough for two phones: a handful of small documents a day.

### Optional model assets

`app/src/main/assets/` is checked for two TFLite models at runtime:

| Asset | Used for | Without it |
| --- | --- | --- |
| `pill_embedder.tflite` | MediaPipe Image Embedder (step 3) | falls back to `HistogramEmbedder`, a Lab-histogram + edge-orientation descriptor |
| `pill_detector.tflite` | MediaPipe Object Detector, Phase 3 | falls back to `PillSegmenter` colour/contour segmentation |

Both are absent from the repo on purpose: they are binaries, and the detector is meant to be
fine-tuned on her own logged photos with Model Maker. The whole pipeline runs without either, and
the Result screen shows which path was taken (`detector` / `segmentation`, and the embedder name)
so it is never a mystery which one answered.

---

## How a dose runs

```
T-60      early window opens; she can clear the dose from here
T         reminder sounds: Take now / Delay / Take at home
T+delay   reminder sounds again   AND   his phone alerts: "9:00 AM pills not taken, 30 min late"
T+2delay  reminder sounds again; his phone escalates once if that setting is on
...       until a pill photo clears it
```

`Take at home` holds the alarm until she arrives, and moves his alert to arrival + delay with a
hard deadline (default T+4h) if she never gets home. All of that is pure functions in
`DoseTimeline`, which is the most heavily tested file in the repo.

The repeat grid is anchored to T rather than to "now", so a phone that was asleep until 10:50
with a 9:00 dose and a 30 minute delay fires at 11:00, not at 11:20.

### Capture

```
quality gate -> find pills -> identify each -> compare counts -> (optional second opinion)
```

Three outcomes, as specced:

- **Verified** — logs itself. There is nothing to decide, and making her tap again would be
  friction for its own sake.
- **Mismatch** — shows which pill is missing, extra or unknown. Retake, or log anyway with a
  reason, which logs as `OVERRIDE` and alerts both phones.
- **Can't tell** — retake. After two failed retakes she can log it as `UNVERIFIED`, which also
  alerts his phone.

An ambiguous identification — best and runner-up med within `AMBIGUITY_MARGIN` — is deliberately
**Can't tell**, not Mismatch. "Retake" is the honest answer there; "wrong pills" is not.

---

## Layout

```
domain/            pure Kotlin: models, DoseTimeline. No Android types.
data/local/        Room: medications, references, slots, events, household, homes, changes
data/prefs/        DataStore: role, pairing, household settings (mirrored on the watcher phone)
data/remote/       Relay interface, RelayPayloads allow-list, Firestore + FCM, live mirror
data/repo/         repositories and entity <-> domain mappers
alarm/             AlarmScheduler, receivers, DoseCoordinator (all dose behaviour)
notify/            three channels, the persistent reminder, the late alerts
home/              Wi-Fi presence, geofence, foreground monitor, trip homes
vision/            quality gate, segmenter, embedder, detector, matcher, pipeline
pairing/           QR payload codec and renderer
ui/                Compose screens, patient and watcher
work/              SyncWorker: the safety net, never the mechanism
```

### Why there is no DI framework

`AppGraph` is lazy fields on the `Application`. Alarm receivers, a foreground service and FCM all
need the same singletons from outside any activity; Hilt would add an annotation processor and
three kinds of entry point to do what twenty lines of `by lazy` already do at this size.

---

## Reliability

| Threat | What handles it |
| --- | --- |
| Doze | `setExactAndAllowWhileIdle`, `USE_EXACT_ALARM` on install (sideload) |
| Exact alarms revoked | falls back to `setAndAllowWhileIdle`: late, not absent |
| Reboot, clock change, timezone change, app update | `RescheduleReceiver` rebuilds every alarm |
| Battery manager killing the app | battery exemption asked for in setup; alarms also rebuilt on every cold start and by the 30-minute worker |
| Android 14 swiping an ongoing notification away | `deleteIntent` re-posts it at once |
| Offline | events queue in Room and in Firestore offline persistence; `SyncWorker` flushes |
| Her phone dead, off or offline | his phone's own T+delay alarm; alert reads "No confirmation received" |
| Lock screen | optional full-screen alarm via `USE_FULL_SCREEN_INTENT` |

Do Not Disturb bypass is each phone owner's own setting; the app does not force it
(`setBypassDnd(false)`).

---

## Privacy

She owns the med list, the schedule, the alert timing, the sharing toggles, the app lock and
unpairing. He gets slot times, labels, dose status and alerts, and no edit access anywhere.

| Stays on her phone | Goes to the relay |
| --- | --- |
| dose photos, reference photos | dose events: slot, scheduled time, logged time, status, reason, lateness |
| embeddings and colour features | dose slots: time, days, pill count, delay, deadline |
| per-pill match detail | the alert delay and the sharing flags |
| imprints | schedule changes, as a line he can read |
| home Wi-Fi name, BSSID, coordinates | — |
| trip homes | — |

Med names reach his phone only if she turns sharing on; with it off an override reads
"1 missing", not which pill. `RelayPayloads.stripNames` does the removal and
`RelayPayloadsTest` checks it. `allowBackup` is off and the backup rules exclude everything, so
nothing lands in a cloud backup either. Dose photos auto-delete after the retention window
(default 30 days, adjustable 1–180).

Schedule edits are written to his log — "Evening dose moved to 9:00 PM" — so a moved dose never
reads as a missed one. Unpairing tells his phone, so silence is never mistaken for missed doses.

---

## Home detection

Wi-Fi primary, geofence backup, manual button always. No added hardware.

Real home is matched by **BSSID**, so a neighbour's identically named network does not count.
Trip homes are matched by **SSID**, because a hotel serves one network name from dozens of access
points — that asymmetry is in `HomePlace.matchesWifi` and it is deliberate.

`HomeMonitorService` runs only while a dose is actually held by `Take at home`, and stops itself
the moment nothing is waiting.

Trip homes: the 50-mile auto prompt (at most one a day), the manual "set current location as
home", and optional calendar import for hotel and Airbnb reservations. All expire on their own and
all stay on her phone.

---

## Tests

```bash
./gradlew testDebugUnitTest
```

The logic that has to be right is pure and tested: `DoseTimelineTest` (timeline, DST, the repeat
grid, one-photo-one-slot), `PillMatcherTest` (identify, compare, lookalike count-only, ambiguity),
`ImageOpsTest` (blur, skin, components, Lab, histogram distance), `QualityGateTest`,
`RelayPayloadsTest` (the privacy allow-list), `PairingCodecTest`, `MatchDetailCodecTest`,
`HouseholdSettingsTest`.

What is not covered by unit tests, and needs a phone: CameraX capture, MediaPipe inference
accuracy, exact alarms firing in Doze, geofence dwell, Firestore rules (use the emulator), FCM
delivery.

---

## What has been verified, and what has not

This was written in a Linux container with no Android SDK (`dl.google.com` is not reachable from
it), so the Android build itself has **not** been compiled here. What was actually run:

- The pure-Kotlin layer — `domain/`, `vision/ImageOps`, `PillMatcher`, `QualityGate`,
  `PillSegmenter`, `PairingCodec`, `DayMask` — was compiled and its **63 unit tests run green**
  in a JVM-only project built from those exact files.
- One of those tests caught a real ordering bug: the quality gate reported "can't see your palm"
  for a frame that was simply too dark, because skin detection needs light. Exposure is now
  checked before palm presence, so she is told to fix the right thing.
- The Android-only code (Compose, Room, CameraX, MediaPipe, Firebase, alarms, receivers) has been
  cross-checked by script for unresolved internal imports, missing Compose imports and
  `AppGraph` members, but it has not seen a compiler.

So: expect the logic to be right, and expect to spend a short pass on Android-side compile
details the first time `./gradlew assembleDebug` runs with the SDK present. Nothing on a phone —
alarms in Doze, geofence dwell, Firestore rules, FCM delivery, MediaPipe accuracy — has been
exercised at all.

---

## Deviations from the spec

**OpenCV is not a dependency.** The spec names it for blur and colour features. Those are exactly
two things — Laplacian variance and a Lab histogram — and at this scale they are a few dozen lines
of Kotlin (`ImageOps`), so the APK carries no native library and no ABI splits for them. MediaPipe
still does the heavy lifting. If a later phase needs real contour work, OpenCV goes back in.

**The Gemini Nano second opinion is an interface with an unimplemented adapter.**
`SecondOpinion` is wired into the pipeline at exactly the specced call site — Mismatch or Can't
tell only, foreground only — and `GeminiNanoSecondOpinion` documents the three steps to finish it.
It is not implemented because the ML Kit GenAI Prompt API is beta and its coordinates and
availability call have moved more than once; guessing at them would have produced code that
compiles against nothing real. `SecondOpinion.unavailable` is used meanwhile and nothing else
depends on it. This is the spec's own Phase 4.

**Pairing verifies the code server-side.** The spec says the watcher scans a QR and that creates
the household. If the watcher phone read the household document to check the code itself, anyone
who learned a household id could read it. Instead the watcher writes the scanned code as
`claimCode` and the Firestore rules compare it, require the household to be unclaimed and
unexpired, and require the same write to burn `pairingCode`. A photographed QR cannot be reused.

**Photos are JPEG in app-internal storage, not MediaStore.** Nothing else can see them, and
`allowBackup=false` keeps them out of backups.

---

## Open questions from the spec, and what the code does

The spec ends with six open questions. None of them blocks the build, so each has a default that
is either a setting or a documented choice:

| Question | What the code does |
| --- | --- |
| Her phone model? | `GeminiNanoSecondOpinion.looksLikeSupportedDevice()` gates the setting; phones outside the tier never see the toggle. Battery exemption is requested on every phone. |
| How many dose times, any as-needed meds? | Unlimited dose times. As-needed meds log via `logAsNeeded`: no slot, no alert, no timer. |
| Pill organizer? | Works unchanged — she pours the slot into her palm. Nothing in the pipeline assumes a bottle. |
| Second escalation, or one alert only? | Setting, `escalateSecondAlert`, **on** by default: a second alert at T+2·delay. |
| Held dose? | Setting, `heldDosePolicy`, defaulting to the empty-palm photo logged as `HELD` with no alert. The alternative closes it as `MISSED`. |
| Med names shared by default? | **Off.** She turns it on. With it off his alerts read "1 missing". |

---

## Build phases

Phase 1 alone delivers the late alerts, which is the point of the app; the AI comes after it is
reliable.

- **Phase 1 — Core.** Done: roles, QR pairing, schedule, reminders, camera capture, late alerts on
  both phones, logs. The capture path needs no model: with no embedder asset the check degrades to
  the fallback descriptor and a weak match produces "Can't tell", never a confident wrong answer.
- **Phase 2 — Matcher.** Done: enrollment, segmentation, embedding match, Verified / Mismatch /
  Can't tell, lookalike warnings.
- **Phase 3 — Detector.** Code done (`PillDetector`), awaiting the fine-tuned asset. Refill
  re-enrollment is a manual "add more photos" today; the automatic "mismatches spiked after a
  refill" prompt is not built.
- **Phase 4 — Extras.** History views and photo retention are done. The Gemini Nano second
  opinion is the interface above.

---

## Known limits

- A photo proves the right pills were in hand at that time, **not that they were swallowed**. The
  spec calls this out and so does the app, on the reminder and on the result.
- The check is a cross-check against her own enrollment, **not a pharmacist**. The bottle label is
  the authority, and the Result screen says so every time.
- Small white round tablets are the hard case. Imprints are a few pixels tall in a palm photo, so
  no OCR is attempted; two of them may well be flagged as lookalikes and only count-checked.
- A refill from a different generic maker can change colour or shape. Today that shows up as
  repeated mismatches and she re-enrolls; detecting the spike automatically is Phase 3 work.
