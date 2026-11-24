> **Superseded by [SPEC.md](SPEC.md), 20 Nov 2026.** Kept for history only. Where this
> file disagrees with SPEC.md, SPEC.md wins. Do not take behaviour from here.

# Pill Check

One Android app on their phone. Before a dose alarm can clear, they photograph that dose's
medicines in the app and their phone checks them on-device. When a dose is late, wrong, partial or
missed, a text goes out from their SIM to everyone on the SMS list.

Built from `Pill Check: Android App Spec` (updated 13 Nov 2026). This README says what is
implemented, what was verified, where the code deviates from the spec and why, and what is left.

---

## The three invariants

Everything else is detail.

1. **A matching photo is the only way to clear a dose.** No dismiss, no skip, no "log anyway".
   The single exception is a *missing-only* result they explicitly logs as a partial dose, which
   texts the SMS list. One code path closes a dose: `DoseCoordinator.closeWithPhoto`.
2. **The alarm always stops.** At the missed cutoff the dose closes as Missed and the SMS list is
   told. A dose that can no longer be cleared cannot keep sounding through the night —
   `DoseTimeline.nextRepeatAfter` returns null past the cutoff, by construction.
3. **Dose photos are never stored.** They arrive as a bitmap, are checked in memory, and are
   dropped. `PhotoStore` has no method that could write one — the one way to be sure is for the
   code not to exist. Only enrollment photos are kept, in app-internal storage.

---

## Running it

```bash
./gradlew assembleDebug          # per-ABI debug APKs
./gradlew testDebugUnitTest      # 115 logic tests
./gradlew installDebug
```

Needs an Android SDK with platform 35 and build-tools 35; point `local.properties` at it with
`sdk.dir=...`. The build produces one APK per CPU architecture rather than one carrying all
four, because MediaPipe ships about 42 MB of native libraries and a sideloaded app only ever has
to run on the phones in front of you:

| Output | Size | For |
| --- | --- | --- |
| `app-arm64-v8a-debug.apk` | 84 MB | the phone |
| `app-x86_64-debug.apk` | 70 MB | the emulator |

Most of what is left is unminified debug dex. A release build shrinks it substantially, but it
needs a signing keystore — and since the updater relies on every release carrying the *same*
signature, that keystore has to be yours, created once and kept out of the repository
(`*.jks` and `*.keystore` are gitignored).

Sideloaded only — no Play Store listing, which is what lets it take `USE_EXACT_ALARM` on install.
Min SDK 29, target 35, built for a Moto G 2026. No server, no account, no second app.

### Which build is on the phone

Sideloading means no store listing and no version anywhere in the launcher, so the
release-candidate tag is stamped where it can actually be seen:

- **on the launcher icon**, as a badge (`rc001`)
- **under the icon**, as the label ("Pill Check rc001")
- in Settings, as the installed version (`0.1.0-rc001`)

All of them, plus the version code, come from one line in `app/build.gradle.kts`:

```kotlin
val releaseCandidate = "rc002"
```

**A candidate is a build that went onto a device.** Bump it once the current one has actually
been installed and tried — not for every compile. A build that never left the machine was never
a candidate for anything, and spending numbers on those makes the tag meaningless, which is the
whole reason for stamping it on the icon.

When you do bump it, re-run the icon generator and rebuild:

```bash
python3 tools/make_launcher_icons.py rc002
```

The generator lays the artwork out on the adaptive icon's 108dp canvas and checks two things
before writing anything: that nothing falls outside the 72dp safe circle, so the badge cannot be
clipped by one launcher's mask and not another's, and that the tag is still readable at launcher
size rather than quietly shrunk into illegibility. A tag too long for the badge is refused.

Themed ("monochrome") icons are tinted to a single colour, so the badge would be unreadable
there; that layer stays the plain pill mark and the tag shows in the label instead.

### Optional model assets

`app/src/main/assets/` is checked at runtime for two TFLite models:

| Asset | Used for | Without it |
| --- | --- | --- |
| `pill_embedder.tflite` | MediaPipe Image Embedder (step 6) | falls back to `HistogramEmbedder`, a Lab-histogram and edge-orientation descriptor |
| `pill_detector.tflite` | MediaPipe Object Detector (Phase 4) | falls back to `MedicineSegmenter` colour/contour segmentation |

Both are absent on purpose: they are binaries, and the detector is meant to be trained offline on
a public pill-image dataset. **The count check always runs regardless**, so the app is useful
before either exists, and the camera screen shows which path answered.

---

## How a dose runs

```
T - early window   dose can be cleared early from here
T                  "9:00 AM: take 4 pills" — Take now / Delay / Take at home
T + delay          alarm sounds again   AND   "9:00 AM dose not taken, 30 min late"
every delay after  alarm sounds again
missed cutoff      alarm stops, dose logged Missed, "9:00 AM dose missed"
```

Both windows scale to the gap between doses, so two dose times close together can never overlap
and one photo can only ever clear one dose:

- **early window** = min(60 min cap, gap to the previous dose × ¼)
- **missed cutoff** = the next dose time − (gap to it × ¼)

With 9:00 AM and 9:00 PM doses the morning dose opens at 8:00 AM (capped) and is Missed at
6:00 PM, matching the spec's worked example. With doses 40 minutes apart the window is 10 minutes
and the cutoff is 30 — and a test asserts the first dose closes before the second one opens.

The repeat is anchored to T rather than to "now", so a phone asleep until 10:50 with a 9:00 dose
and a 30 minute delay fires at 11:00, not 11:20.

### Capture

One tap: the alarm opens straight onto the camera, which takes the photo by itself once the
medicines are in frame, in focus and steady for about a second. No confirm step. Results draw
over the live preview, and fixing the problem retakes automatically — `AutoCaptureGate` waits for
the picture to actually change before re-arming, so a motionless phone does not fire twice at the
same wrong photo.

Pipeline order, as specced: exposure and glare → blur → find medicines → **count check (always)**
→ dose signature → per-pill identity.

Outcomes: **Match** logs itself and closes the camera. **Missing medicines only** offers one-tap
*Log partial dose*. Anything else shows the specific retake message. Two wrong-medicine photos in
a row on one dose — extra, wrong or unknown, not image quality or missing — texts the SMS list.

### The dose signature

The question they are actually answering is "is this the right handful for this dose?", which is an
easier question than naming every pill. Three indistinguishable white tablets plus one yellow
oval is still a distinctive *ensemble*. `DoseDescriptor` builds an order-invariant descriptor from
the mean embedding, mean colour histogram, sorted size ratios, shape spread and pill count;
`DoseSignature` keeps a running mean and variance with Welford's method, so no past photo or
feature vector is retained. After ten matching photos it becomes the primary identity verdict and
can override a per-pill identity complaint — but never the count check.

---

## Layout

```
domain/        pure Kotlin: models, DoseTimeline, ExpectedDose. No Android types.
data/local/    Room: medications, references, dose times, log, alarm state, signatures, organizer
data/prefs/    DataStore: alert delay, cutoff fraction, travel distance, app lock, update URL
data/repo/     repositories and entity <-> domain mappers
sms/           AlertComposer (exact wording), outbox, SmsManager sender, dispatcher
alarm/         AlarmScheduler, receivers, DoseCoordinator (all dose behaviour)
notify/        two channels, the persistent alarm, the refill pop-ups
home/          Wi-Fi presence, geofence, foreground monitor, travel mode
vision/        quality gate, segmenter, embedder, detector, matcher, signature, auto-capture,
               organizer grid, homography, pipeline
export/        CSV and black-and-white PDF
update/        release-manifest check and PackageInstaller
ui/            Compose screens
work/          SMS retries and maintenance — the safety net, never the mechanism
```

`AppGraph` is lazy fields on the `Application` rather than a DI framework: alarm receivers, a
foreground service and two workers all need the same singletons from outside any activity, and
twenty lines of `by lazy` do that with less machinery.

---

## Reliability

| Threat | What handles it |
| --- | --- |
| Doze | `setExactAndAllowWhileIdle`, `USE_EXACT_ALARM` on install |
| Exact alarms revoked | falls back to `setAndAllowWhileIdle`: late, not absent |
| Reboot, clock change, timezone change, app update | `RescheduleReceiver` rebuilds every alarm |
| Battery manager killing the app | battery exemption asked for at setup; alarms also rebuilt on every cold start and by a 6-hourly worker |
| Android 14 swiping an ongoing notification away | `deleteIntent` re-posts it at once |
| A text failing to send | the outbox retries with exponential backoff; a late alert that silently failed would be the worst failure this app has |
| A dose that can never be cleared | the missed cutoff closes it and texts |
| Lock screen | optional full-screen alarm via `USE_FULL_SCREEN_INTENT` |

The 15-minute floor on the alert delay is not arbitrary: `setExactAndAllowWhileIdle` is throttled
in Doze to roughly one firing per app every nine minutes, so a shorter repeat would be a number
the app could not honour. Do Not Disturb bypass stays the phone owner's own setting.

---

## Privacy

| Stays on their phone | Goes out in a text |
| --- | --- |
| dose photos — never stored at all | dose time, status, medicine names |
| enrollment photos, embeddings, colour features | how late a dose was |
| the dose log (exported only when they choose) | the reason a dose was partial |
| home Wi-Fi name, router ID, coordinates | days of supply left, for a refill |
| the travel home | — |
| delays, retakes, whether they were away | — |

Delays, retake counts and "waiting until home" live in `AlarmState`, which is deleted when the
dose closes and never copied into the log — which is why the log has no column for any of them.
`LogCsvTest` asserts the export carries no image, delay or location field, and
`AlertComposerTest` asserts no text does either. `allowBackup` is off and the backup rules exclude
everything, so nothing lands in a cloud backup. Only the export folder is shareable through the
`FileProvider`.

---

## Home, travel and the organizer

Home is matched by **router ID**, so a neighbour's identically named network does not count. A
travel home is matched by **network name**, because a hotel serves one name from dozens of access
points — that asymmetry is in `Place.matchesWifi` and it is deliberate. `HomeMonitorService` runs
only while a dose is actually held by Take at home, and stops itself the moment nothing is
waiting. Location is asked when they set home, not at first launch.

Travel mode is a short conversation, so it is modelled as one: `TravelMode.evaluate()` returns the
next question to ask and the UI asks exactly that — are you traveling, set this as home, when do
you return or move on. "No" parks the question for a week at that location, keyed to a ~11 km grid
plus the Wi-Fi name.

The organizer fill check finds the box as the one large non-background region, takes its corners
as the extremes of x+y and x−y, flattens it with a projective transform (`Homography`, solved
with an 8×8 Gaussian elimination and sampled bilinearly), then cuts it into the configured grid
and checks each compartment against its dose. If it cannot resolve enough compartments it falls
back to one photo per day. Pill counts drop at a verified fill, because that is when pills leave
the bottle — and a dose whose compartment is in the organizer deliberately does *not* also
decrement, which would count every pill twice.

---

## Tests

```bash
./gradlew testDebugUnitTest
```

**115 unit tests, all passing.** `DoseTimelineTest` (windows, cutoff, repeat grid, DST,
one-photo-one-dose), `ExpectedDoseTest` (carry-over rules and how a photo is split between a dose
and the missed dose it carried from), `PillMatcherTest`, `CheckMessagesTest` (the retake copy),
`AlertComposerTest` (the exact text wording), `LogCsvTest` (the export's seven columns),
`DoseSignatureTest`, `AutoCaptureGateTest` (the capture timing rules), `HomographyTest`,
`QualityGateTest`, `ImageOpsTest`.

Not covered, because it needs a phone: CameraX capture, MediaPipe accuracy, exact alarms firing
in Doze, geofence dwell, real SMS delivery, `PackageInstaller`.

---

## What has been verified, and what has not

**The app compiles.** `./gradlew assembleDebug` is green, with zero compile errors, and the APK
has been inspected rather than just assumed: package `com.pillcheck.debug`, version
`0.1.0-rc001`, label "Pill Check rc001", targetSdk 35, arm64-only native code in the arm64 split,
and the SMS, camera, exact-alarm and background-location permissions all present.

**115 unit tests pass**, over the pure-Kotlin layer: `domain/`, and the parts of `vision/`,
`sms/` and `export/` with no Android dependency.

Four defects were found by actually building and running rather than by reading:

- the quality gate reported "can't see the medicines" for a frame that was simply too dark,
  because finding them needs light; exposure is now checked first
- the "pills are touching" heuristic fired on a lone capsule, because one elongated blob looks
  like two tablets stuck together; it now uses the dose's expected count and a circularity
  threshold taken from the real numbers
- `PrimaryAction` declared `onClick` before its optional parameters, so a trailing lambda could
  not bind to it and every `PrimaryAction("x") { ... }` call site failed to compile
- `FillCameraScreen` called a suspend function inside an ordinary lambda

**Not verified, because it needs a phone:** CameraX capture, MediaPipe accuracy, exact alarms
firing in Doze, geofence dwell, real SMS delivery, and `PackageInstaller`. Nothing here has run
on a device.

---

## Deviations from the spec

**OpenCV is not a dependency.** The spec's stack names it for exposure, glare, blur, colour and
the organizer grid. All five are implemented in Kotlin instead — `ImageOps` (Laplacian variance,
exposure, Lab conversion, dominant-colour background estimation, connected components) and
`Homography` (the projective solve and warp) — which is about 400 lines and keeps the APK free of
a native library and its ABI splits. Both are isolated behind those two files, so switching to
OpenCV is a contained change if you would rather have it; say the word and I will.

**Two messages exist that the spec's retake table does not list.** "Can't see the medicines. Put
them on a surface that isn't the same colour." fires when nothing stands out from the background
— a white tablet on a white counter. And *Log partial dose* is offered only when at least one
medicine was actually found: a "partial" dose with nothing in the photo would be a missed dose
dressed up as a taken one.

**A partial dose logged after the late text sends two texts.** The spec lists "partial dose
logged" and "taken after the late text" as separate alert types, each switchable per recipient, so
both fire when both apply.

**Enrollment is required before a medicine can join a dose**, as the spec says, but the count
check still runs with nothing enrolled — it just cannot say *which* medicine is missing, so a
short count credits nothing and cannot be logged as a partial.

---

## Spec feedback, and what the code does with it

The spec's resolution table answers the earlier round. Four things in this build go slightly
beyond it:

- **A changed dose resets its signature.** The learned handful describes the old prescription, so
  comparing against it after an edit would be comparing against something that no longer exists.
- **Clock drift.** The spec says the device clock drives alarms, and it does. Worth knowing: a
  phone whose clock jumps re-derives every window from the prescription on `TIME_SET`, so the
  schedule self-corrects, but a dose in flight can close early or late across a large jump.
- **The SMS outbox.** The spec says texts, not how they survive a failed send. They are queued per
  recipient and retried, because a late alert is the one thing that must not silently vanish.
- **The update manifest must be HTTPS**, and the APK too. The signing key is the only thing between
  a release host and their phone.

---

## Known limits

- A photo proves the medicines were present, **not that they were swallowed**. The spec says so
  and the app says so, on the alarm and on the result.
- The check is a cross-check against their own enrollment, **not a pharmacist**. The label is the
  authority.
- Small white round tablets are the hard case. Imprints are unreadable in a phone photo so no OCR
  is attempted; two of them will likely be flagged as lookalikes and only count-checked. The dose
  signature is the answer to that, and it needs ten matching photos per dose time before it helps.
- A refill from a different generic maker can change colour or shape. Today that shows up as
  repeated mismatches and they re-enrolls; detecting the spike automatically is not built.
- A white pill on a white surface will not be found. The retake message says to change surface.
