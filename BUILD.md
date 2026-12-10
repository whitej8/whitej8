> **History only, from 10 Dec 2026.** Nobody maintains this. It is a work order built entirely
> from pointers into `SPEC.md`, which is itself history now, so its sequencing and its blocked-on
> list are both out of date. The user decides what gets built next.
>
> Its "Traps the old build already found" section is still worth reading once.

# Dosed, build order

A work order, not a specification. 23 Nov 2026.

## Precedence, and the one rule about this document

**`SPEC.md` is the single source of truth. This document contains no requirements.**

Every item below is a pointer into a SPEC.md section plus a statement of when it is finished.
Where this document appears to state behaviour, it is wrong and SPEC.md wins. If something here
contradicts SPEC.md, that is a defect in this file; fix it here rather than deciding between them.

That rule is not pedantry. The project was rebuilt from scratch because three documents were
simultaneously authoritative and nobody could say which one described the app. Do not recreate
that.

---

## Blocked on, before the relevant work can start

1. **A photo corpus.** Real images on the laptop, shot on the phone, with ground truth: both faces
   of each enrolled medicine as references, then dose photos covering a pass, two deliberately
   overlapped pills that should read Done, a pill from the wrong bottle that must be caught, an
   overcount, and a white tablet on a white counter. **Blocks the check.** Without it the matcher
   gets developed by guessing on a phone, which is exactly how the old build's thresholds ended up
   unvalidated.
2. **Caregiver name and number** for testing. **Blocks the caregiver work.** The name is
   load-bearing: it labels the Call button.
3. **MMS test number, and whether the phone's SIM is the one that will carry caregiver texts.**
   **Blocks the MMS spike.**
4. **An API key** for the second opinion, and a note of when it must be rotated. **Blocks the
   second opinion only**, not the local check.

Everything else can proceed.

---

## Ground rules

- **Approval before implementation.** Compile the issues, discuss the solution, then build. Never
  build, install or bump the build tag without an explicit go-ahead.
- **Batch builds.** Accumulate changes and push when a set of issues is addressed, not per change.
- **Do the device work directly**: build, install, read logcat. Do not hand over commands to run.
- **Build tags are `bc`, starting at `bc001`.** Only a build that reaches the phone gets a number,
  numbers are never reused, and `versionCode` never goes backwards. SPEC.md section 19.
- **Keep the logic that has to be right in pure Kotlin with no Android imports, and test it.** It
  is the only layer verifiable without a phone, which is why it is worth arranging the code so that
  as much as possible lives there.
- **No `fallbackToDestructiveMigration`, ever.** After the first real install, a schema change gets
  a real migration, verified by staging the old version and confirming the rows survived.
- **A green build and a passing suite are not done.** The old build ended crash-free with 165
  passing tests and everything past the import step had never been seen on a screen.
- **Short responses. No em dashes in prose written for the user. No gendered references** to the
  user or any end user: "you" in UI copy, "they" in comments and docs.

---

## The repo

    C:\Users\Marita\Projects\pillcheck
    branch claude/implement-sksfxh
    remote https://github.com/whitej8/whitej8.git

The folder is still named `pillcheck` while the app is `com.dosed`. A rename to `dosed` is wanted
but could not be done while a session held the folder open. Use the path above until it moves.

**State: nothing has been built from SPEC.md.** The working tree is commit `fcfaccc` plus `SPEC.md`
and three one-line banners on the superseded docs. An earlier scaffold existed and was deleted
deliberately, so that what gets built is built from an agreed spec.

The old 98-file implementation is in the working tree and at `fcfaccc`. **It is reference, not
foundation.** Read it for what was tried; take no decisions from it. `README.md`, `HANDOFF.md` and
`SPEC-MODIFICATIONS.md` are superseded and each says so at the top.

### Carry over, and only this

| From | Why |
| --- | --- |
| `domain/PrescriptionParser.kt` | Parses the real MyChart export correctly. The only part of the old app proven on real data. |
| `test/.../PrescriptionParserTest.kt` | The 22 cases that hold it to that. |

Both are pure Kotlin with no Android imports, so they move by changing the package line.

The old `vision/` package is **worth reading** before writing the new matcher, because its
primitives and their tests encode real device failures. It is **not worth porting**: its verdict
model is the one SPEC.md section 5 replaces, and porting it brings that model along.

### Project shape

Package `com.dosed`. Kotlin, Compose, Material 3, min SDK 29. Room at schema version 1. CameraX,
DataStore, WorkManager, AlarmManager with exact alarms, ML Kit text recognition, PDFBox-Android.
Hand-rolled dependency graph rather than a framework: lazy fields on the Application, because
receivers, a service and a worker all need the same singletons from outside any activity.

Deliberately absent, each for a reason in SPEC.md section 16 or 17: Play Services location,
androidx.biometric, androidx.fragment, Firebase, OpenCV.

---

## The work

Not phases. The only ordering that matters is the dependencies noted at the end.

| # | Work | SPEC.md | Done when |
| --- | --- | --- | --- |
| 1 | Scaffold: project, dependency graph, navigation, Room v1, per-ABI split, tag on icon and label | 15, 19 | Installs and launches on the phone |
| 2 | Import: parser carried over, PDF text extraction, bottle-label OCR, review screen | 7 | The real MyChart export imports correctly, a parse error is visible against the source line, and the six gaps below are covered |
| 3 | Medicines and schedule: medicine detail, all dose times on one screen, drag between times and between the two contents groups, as-needed, lapsed courses | 7, 8 | A medicine moves between dose times and between groups by drag |
| 4 | Reference photos: walkthrough, per-form wording, both faces, retake-replaces | 9 | Every medicine in a dose has its faces, taken in one pass |
| 5 | Alarms: dose timeline, ongoing notification and its actions, Doze survival, reschedule on boot and clock change, missed cutoff | 3 | Alarms fire in Doze and the cutoff closes a dose |
| 6 | Camera and auto capture | 5 | Fires by itself on steady pills, releases the preview on back |
| 7 | **The check** | 5 | Against the corpus, in pure Kotlin, before any screen is built around it |
| 8 | Clearing a dose: override, no-camera escape hatch, no-image dose, photo written on override only | 4 | A dose clears by hand, and clears with the camera permission revoked |
| 9 | Caregiver: name, number, optional email in setup; the five messages and only those; outbox with retries; Call button | 6 | Each of the five seen arriving |
| 10 | Second opinion | 5 | A local failure is cleared by the cloud without the screen ever waiting |
| 11 | Home: Wi-Fi identity at the alarm, callback and timed check while held, Wi-Fi-off prompts, manual I'm home | 10 | A held dose releases on arrival, and Wi-Fi off is reported |
| 12 | Settings: every value, with its default and range | 13 | Each one changed and seen taking effect |
| 13 | History and export: day log, CSV and PDF, override photos at retention | 12 | An export opens, with no image, location or retake column |
| 14 | Stock: total and box, decrement at the dose, reorder on bottle stock | 12 | The worked example fires: 30 on hand, 10 to the box, reorder at 20 |
| 15 | Organizer check | 11 | One real box read correctly, one wrong one caught |
| 16 | Setup wizard tying it together | 14 | Walked end to end, rotating at every step |

### Import: tests the spec requires and the suite does not have

Reviewed 24 Nov against 39 passing tests in `PrescriptionParserTest`, `MedicationListSectionTest`
and `ImportPlanTest`. The implementation handles all six of these correctly. **None of them is
tested**, and each one is a rule that regresses silently. Ranked by what a regression costs.

1. **The two expiry rules are different rules, and the difference is the whole point.** Dropping a
   line at import may use supply arithmetic plus a grace period. Deciding `endsOn`, which is what
   stops a reminder, may use **only** a stated expiry or refills-lapse date. SPEC.md section 8 says
   why: a chronic medicine dispensed 30 days at a time and quietly renewed looks identical to a
   finished course, and switching off a live reminder is a missed dose. Pin both, and pin that they
   are not the same predicate. Someone will eventually try to simplify them into one.
2. **The source line is kept character for character.** The review screen's only job is catching a
   parse error, and it does that by showing the row against the line it came from (SPEC.md section
   7). If the line is normalised, trimmed or reflowed on the way through, that screen has nothing
   to compare against and its purpose quietly disappears.
3. **Two strengths of the same drug are two medicines**, not a duplicate. Real med lists carry
   lamotrigine 150 mg and 100 mg as separate entries. The dedupe key is name plus strength, which
   is correct, but the only test for it uses an identical name *and* strength, so a change to
   deduping on name alone would pass the suite and silently merge a real prescription.
4. **`1,000 mg` is a thousand milligrams.** It was read as 1.000 mg once already. A named,
   fixed bug with no regression test is a bug waiting to come back.
5. **A `2 %` solution has a strength.** Also previously dropped, as not-a-medicine.
6. **Prescriber and directions are kept verbatim**, along with the written date, day supply,
   refills and valid-until. They are what a medicine's detail screen reads out, and nothing
   currently proves they survive the parse.

**Dependencies.**

- The **MMS spike** comes before #9. One button, one number, one JPEG, throwaway code, behind a
  debug entry in the real app so it exercises the shipping carrier path. It decides whether a text
  can carry the image at all, and it is the first thing worth finding out.
- The **two contents groups** (#3) come before #7, because they decide what the expectation
  contains.
- **#7 before #10**, because the second opinion is only consulted on a local failure.
- **#7 before the screens around it**, because the check is the only part of the build that can
  force SPEC.md section 5 to change. If it cannot meet the standard there, that is a finding to
  bring back, not something to paper over in the UI.

---

## Must be seen on the phone

None of this was ever verified on the old build, which is how it drifted. A build that has not
shown these has not been tested.

- The dose check, end to end
- A dose cleared by hand
- A dose cleared with the camera permission revoked
- Each of the five caregiver messages arriving
- A dose whose contents are all in the no-image group clearing with no camera
- Two deliberately overlapped pills reading as **Done**
- A pill from the wrong bottle being caught
- An overcount being caught
- Alarms firing in Doze
- The missed cutoff closing a dose and stopping the alarm
- The Wi-Fi-off notification while a dose is held
- `HomeMonitorService` stopping itself when nothing is waiting
- The timed home check cancelling itself after a dose closes
- The organizer check against a real pill box

---

## Traps the old build already found

Worth knowing before writing the same code again. None of these are requirements; they are scars.

- **Check exposure before anything else.** The old quality gate reported "can't see the medicines"
  for a frame that was simply too dark, because finding them needs light.
- **Auto capture must wait for the picture to change** before re-arming, or a motionless phone
  fires twice at the same bad frame.
- **CameraX may refuse to bind preview, still capture and frame analysis together** on budget
  hardware. If analysis has to be dropped, analyse the preview stream directly, and never fall back
  silently.
- **"Pills are touching" needs the expected count and a circularity threshold**, not area alone: a
  lone capsule is one elongated blob and read as two tablets stuck together.
- **Every declared permission needs code behind it, and every permission the code needs must be
  requested.** An audit of the old build found four declared and requested nowhere, and one with no
  code at all. The worst was `SEND_SMS`: texts failed, the outbox retried and gave up, and nobody
  was told, so a missed dose produced silence indistinguishable from a dose taken on time. Re-run
  that audit before every build that goes on the phone.
- **Mind the status bar inset**, and not one screen at a time. The old build clipped a screen title
  for want of one.
- **The screen must stay on while the camera is open.** The display timing out mid-capture, with
  someone holding pills and not touching the phone, was found by using it.
- **A `versionCode` that goes backwards needs an uninstall**, which deletes the database and every
  reference photograph.
