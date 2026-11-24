> **Superseded by [SPEC.md](SPEC.md), 20 Nov 2026.** Kept for history only. Where this
> file disagrees with SPEC.md, SPEC.md wins. Do not take behaviour from here.

# Handoff

Written for a Claude Code session starting fresh on this repository, on the laptop. Read
`README.md` first for what the app is and why it is built this way; this file covers what is
done, what is not, and how to pick it up.

## Why you are here

The work so far happened in a cloud container, which has no network path to the phone on the
home Wi-Fi, so every build had to be downloaded and installed by hand. Running locally fixes
that: `adb` is on the same network as the phone, and `./gradlew installOnPhone` does the whole
thing in one step.

## The repository

Everything is on GitHub, on a branch off the default one:

    https://github.com/whitej8/whitej8
    branch: claude/implement-sksfxh

```bash
git clone -b claude/implement-sksfxh https://github.com/whitej8/whitej8.git pillcheck
cd pillcheck
```

Push normally — access was blocked for most of the previous session (the Claude GitHub App was
not installed on the repository) and was granted at the end, so every commit up to `b7262ce` is
on the remote and local matches it. If an earlier copy came from a git bundle instead, point it
at the real origin and pull rather than carrying on from the bundle:

```bash
git remote set-url origin https://github.com/whitej8/whitej8.git
git pull --ff-only origin claude/implement-sksfxh
```

Work on `claude/implement-sksfxh` or branch off it. Nothing has been merged to the default
branch, and no pull request has been opened — raise one only if asked.

## The device

A Moto G 2026, paired over wireless debugging.

```bash
adb connect 192.168.0.104:35307          # the port changes whenever it is toggled
./gradlew installOnPhone -Pdevice=192.168.0.104:35307
```

If `adb connect` is refused, re-pair: on the phone, Developer options → Wireless debugging →
*Pair device with pairing code*, which shows a **different** port, then
`adb pair 192.168.0.104:<pairport>` and enter the code. The code expires when that dialog closes.

The phone shows up twice when connected (once over IP, once over mDNS), so plain `installDebug`
fails with "more than one device". That is why `installOnPhone` exists and takes `-Pdevice`.

## State

Builds clean, installed and running on the phone as **rc002** (versionCode 2).

**Verified:** 138 unit tests pass over the pure-Kotlin layer — `domain/`, and the parts of
`vision/`, `sms/` and `export/` with no Android dependency. The APK's own metadata has been
checked with `aapt2`, not just the build log.

**Tried on the phone:** install, first run, setup, and the start of medicine enrollment.

**Never run on a device:** the on-device check end to end (MediaPipe matching, auto-capture
timing), alarms firing in Doze, the missed cutoff, geofence dwell, real SMS delivery,
`PackageInstaller` updates, and the organizer fill check. Treat all of it as unproven.

### Found by testing on the phone, already fixed

1. The display timed out and locked part-way through enrollment — auto-capture waits for them to
   hold still, so they are handling pills and not touching the screen. `AutoCamera` now holds the
   screen on.
2. The camera preview was black: the camera screens never requested the CAMERA permission, and
   setup only offered it as an optional button. CameraX then failed to bind silently.
3. An audit of all declared permissions after that found the same shape of bug in three more —
   SEND_SMS (the worst: texts fail, the outbox retries and gives up, and nobody is ever told, so
   a late dose produces silence indistinguishable from a dose taken on time),
   REQUEST_INSTALL_PACKAGES, and USE_FULL_SCREEN_INTENT. BLUETOOTH_CONNECT was declared with no
   code behind it at all and was removed.

### Still unexplained

If the camera preview is **still** black after granting the permission, look at the shutter
button's label. "Tap to take the photo" instead of "Take it now" means CameraX could not bind
preview + still capture + frame analysis together — not guaranteed on budget camera hardware —
and fell back to dropping frame analysis. If that is what is happening, the capture path needs
restructuring to analyse the preview stream directly rather than running a separate analysis
stream. See `ui/common/AutoCamera.kt`.

## Outstanding work

Three things were asked for. One is done.

### 1. One-command install — **done**

`:app:installOnPhone` in `app/build.gradle.kts`.

### 2. Import a prescription from a PDF — **parser done, nothing else**

`domain/PrescriptionParser.kt` is written and tested (`PrescriptionParserTest`, 22 cases). It
takes the text of a prescription or pharmacy label and proposes medicines, doses per day, times,
pack size and as-needed status, marking its own uncertainty. It is pure Kotlin and has no
Android dependency.

What is **not** built:

- **Extracting text from the PDF.** `com.tom-roush:pdfbox-android:2.0.27.0` (Apache 2.0) is on
  Maven Central and resolves. Add it, open the file through the Storage Access Framework, run
  `PDFTextStripper`, and feed the result to `PrescriptionParser.parse`. Call
  `PDFBoxResourceLoader.init(context)` once before use.
- **A review screen.** This matters more than the parsing. A misread dose is a dosing error, so
  nothing the parser produces may be applied on its own: show every proposed medicine beside
  the line it came from, make each one editable, require explicit confirmation, and keep the
  spec's existing stance that the label is the authority. `Confidence.LOW` entries and the
  `notes` list are there to be shown, not hidden.
- **Scanned PDFs.** `PrescriptionParser.parse("")` returns a warning saying so. There is no OCR;
  adding ML Kit text recognition over `PdfRenderer` output would cover photographed labels, but
  it is not there.

One thing a PDF can never supply: the enrollment photos. Import saves typing, not enrollment —
each medicine still needs 8 to 10 photos before the camera check can recognise it. Say so on the
screen.

### 3. Setup wizard — **not started**

`ui/screens/SetupScreen.kt` is a checklist, not a wizard: four cards plus a block of permission
cards, with a Done button enabled once there is one enrolled medicine, one dose time and
notifications. It works but it does not lead anyone through anything.

Wanted: a linear wizard with a step at a time and visible progress. A sensible order —

1. Welcome, and what the app will and will not prove
2. **Import a prescription (optional, skippable)** — feature 2 above
3. Medicines, including enrollment photos
4. Dose times
5. Who gets texts, and the alert delay
6. Home (optional)
7. Permissions
8. Done

Import must be skippable, and skipping it must land in exactly the same place as using it.

Note that `SetupScreen` currently also carries the permission requests. If the wizard replaces
it, keep those — and keep the `PermissionBanners` on Today, which catch anything revoked later.

## How this project is meant to be worked on

Three invariants hold the design together. They are in `README.md` in full, but briefly:

1. **A matching photo is the only way to clear a dose** — no dismiss, no skip, no "log anyway".
   The single exception is a missing-only result logged as a partial dose.
2. **The alarm always stops.** At the missed cutoff the dose closes as Missed and the SMS list is
   told, so a dose that can no longer be cleared cannot sound all night.
3. **Dose photos are never stored.** `PhotoStore` has no method that could write one.

The logic that has to be right is pure Kotlin with no Android imports, and is tested. Keep it
that way: it is the only part that can be verified without a phone.

## Known loose ends

- `versionCode` is derived from the RC tag, so moving *backwards* to an earlier candidate is
  refused and needs an uninstall, which clears the enrolled medicines.
- The release build is unsigned. The updater refuses any release not signed with the same key, so
  a keystore has to be created once and kept out of the repository (`*.jks`, `*.keystore` are
  gitignored) before there can be a real release.
- OpenCV is in the spec's stack but not in the build; the five things it was wanted for are
  implemented in Kotlin in `vision/ImageOps.kt` and `vision/Homography.kt`. Swapping it in is a
  contained change if preferred.
