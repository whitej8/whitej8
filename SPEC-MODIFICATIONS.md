> **Superseded by [SPEC.md](SPEC.md), 20 Nov 2026.** Kept for history only. Where this
> file disagrees with SPEC.md, SPEC.md wins. Do not take behaviour from here.

# Dosed — modifications to the original spec

Hand this to a new session alongside the original handoff document and the flow sheets.

The **original spec** is that handoff document plus the flow sheets. Everything below is a change
made to it during the build, taken from what the user asked for in conversation. **Where the two
disagree, the user's instruction wins** — the flow sheets are out of date wherever this list says so.

- **Built** = in rc012, installed on the phone (192.168.0.104, moto G).
- **Open** = raised and never resolved.

Repo: `C:\Users\Marita\Projects\pillcheck`, branch `claude/implement-sksfxh`. Working tree is
uncommitted. Package `com.pillcheck` (debug installs as `com.pillcheck.debug`).

---

## 1. Purpose and principles

- **The app proves nothing.** The spec was written around evidence. It is not evidence — it is
  friction, plus the chance to check the pills are the right ones. The user's words: *"I'm not
  trying to prove she took her meds. just make it harder to clear the alarm without taking the
  pills and we might as well use the opportunity to verify its the correct pills."* Drop all
  proof/evidence language. **Built.**
- **A false rejection is the expensive error.** Because the check is friction rather than proof,
  wrongly refusing a correct dose costs more than letting a wrong one through. This inverts the
  usual precision bias. **Built.**
- **No choices.** *"remember that someone who really needs this app doesnt think clearly so the
  dont need choices."* One default path, fallbacks behind it, never a menu of equal options.
  **Built.**
- **Less copy, no information screens.** *"UI should be self explanatory so we shouldnt need a lot
  of info screens."* Counts, progress text and explanatory paragraphs removed wherever not
  load-bearing. **Built.**
- **No gendered references** to the user or to an end user, in the app or in code comments.
  *"dont refer to sex of user. my wife isnt the only potential user."* **Built.**

## 2. Adding medicines

- **Prescription import is the default, not one option of three.** *"add medications is the
  fallback default to prescription upload."* Setup opens the file picker immediately; photographing
  a bottle and typing one in appear only if the picker is backed out of. **Built.**
- **Everything found is imported.** The per-line approval pass is replaced by a review/edit screen
  with everything already selected — a name and a strength out of context are not something anyone
  can usefully judge. Corrections happen afterwards, against the bottle. **Built.**
- **Expired prescriptions are left out entirely,** not imported switched off. *"ignore expired
  prescriptions"* / *"only expired meds should be ignored."* The parser reads the export's own
  dating lines (expiry, prescribed date, day supply, refills-before) and drops finished courses,
  reporting how many it dropped. **Built.**
- **Supplements and over-the-counter items are asked for** alongside prescriptions. *"ask for
  additional things like suplements."* They are in the same handful, so leaving them out makes the
  pill count wrong at every dose. **Built.**
- **A pill bottle label is a way in,** read on-device (ML Kit OCR), through the same parser.
  **Built.**
- **Thousands separators and percentages are dosing facts, not formatting.** `1,000 mg` is a
  thousand milligrams (was read as 1.000 mg); a `2 %` solution has a strength (was dropped as
  not-a-medicine). **Built.**
- **The prescriber and the directions are kept,** rather than parsed and discarded. **Built.**

## 3. Scheduling doses

- **All dose times on one screen; drag a medicine between them to reschedule.** *"display all
  dosage times on 1 screen, user can drag meds between doage times to reschedule."* **Built.**
- **Separate blocks per time.** A combined "9 AM / 9 PM" list is wrong: *"dosages at 9AM and 9PM
  can not be a single list."* **Built.**
- **No checkboxes on the schedule.** *"what do the checks mean? unchecked meds are excluded by the
  user. only expired meds should be ignored. unscheduled meds should appear but be unscheduled drop
  the checkboxes. dragging meds into a schedule block should schedule them."* A medicine is either
  in a time block or in Unscheduled. **Built.**
- **Add a dose time from that screen.** *"add a button to create new schedule times as needed."*
  **Built.**
- **No stated frequency means as-needed, and as-needed is never scheduled.** *"if there is no time
  designated it isnt a repeat med and should not be checked by default."* An as-needed medicine
  appears, unscheduled, and is not reminded about. **Built.**
- **Different amounts at different times is normal, not an edge case.** *"she takes multiple pills
  of the same medication the dr has a total mg dosage with requrires multiple pill sizes. this isnt
  an unusual state."* Carried as "1 then 2", never averaged into one number — halving an evening
  dose is a dosing error, not a rounding one. **Built.**
- **First dose time is configurable,** default 9 AM, and moving it moves the whole proposed day.
  Times are stated outright ("9 AM and 9 PM"), never "spread evenly". **Built.**
- **Reminders stop when a course runs out.** *"not all perscriptions are open ended. reminders for
  meds should stop occurring for inactive med."* **Only a stated expiry or refills-lapse date can
  stop a reminder** — supply arithmetic cannot, because a chronic medicine dispensed 30 days at a
  time and quietly renewed looks identical to a finished course, and switching off a live reminder
  is a missed dose. A lapsed course is announced on Today with a one-tap "It has been renewed" that
  re-arms its alarms immediately. **Built.**
- **Redundant copy removed.** "Different amounts at different times. Two dose times, not one."
  directly under ", twice a day" said the same thing twice. **Built.**

## 4. Reference photos

- **Photos are required where matching needs them.** *"if photos are necessary for matching then
  make them required."* This supersedes the earlier idea of sourcing published pill images instead.
  **Built.**
- **The user is walked through taking them,** one medicine at a time, with a success step and
  automatic advance to the next — not a list to keep revisiting. *"if images are needed then walk
  the user thru taking them."* **Built.**
- **Instructions are specific and change by form.** "Please place 1 pill on a dark surface", then
  "Now turn it over"; liquids, inhalers and anything else get their own wording. *"remember not all
  medicines are in pill form this text should change as needed."* **Built.**
- **No counts anywhere.** *"1 of 10 implies you want 10 images drop the text"* / *"image count is a
  useless metric."* **Built.**
- **Button copy names the job, not the mechanism.** Never "take an image": *"the button should read
  setup up dose or complete dose. needs image is useless the dosage is incomplete."* **Built.**
- **Retaking replaces.** A refill that looks different is the reason to retake, so the old photos
  are wrong rather than extra evidence. *"if pill dont match at refill them retaking images needs to
  be an option."* **Built.**
- **The count question is optional** and reads "Skip for now", not "I don't know". A skipped count
  must not trigger a refill alarm (count 0 ≠ out of stock). **Built.**

## 5. The alarm and clearing a dose

- **A dose clears with a matching photo or a delay button, nothing else.** **Built** (restated from
  the original spec; it is an invariant).
- **Delay is 10 minutes, not 30.** *"delay 10 min instead of 30."* **Built.**
- **A failed check suggests a correction and allows a retake,** and the user can clear it themselves
  if they verify the pills were taken. *"on fail suggest correction. and allow retake user can clear
  if they verify pills were taken."* **Built.**
- **Viewing the dose screen silences the alarm; losing focus resumes it.** *"viewing the screen
  silences any alarms however if we lose focus alarm should resume."* **Built.**
- **Clinical wording on failures** — "Med B not found.", "1 pill too many." — not conversational
  phrasing. **Built.**
- **The alarm always stops at the missed cutoff.** Invariant, unchanged.
- **Dose photos are never stored.** Invariant, unchanged. There is deliberately no code path that
  could write one.

## 6. Home and away

- **No "I'm home" confirmation.** *"I dont like the i'm home confirmations. treat it like the active
  alarm."* **Built.**
- **Remind 5 minutes after rejoining the home wifi.** *"which should remind 5 mins after rejoining
  wifi."* **Built.**
- **Background permissions are part of setup,** because the app has to act when it is not open.
  *"app will need permissions to run behind the scenes."* **Built.**
- Home is matched by router ID, not just the network name, and never leaves the phone.

## 7. Navigation and screens

- **A menu with direct links,** from Today. *"add a menu with direct links to things like Medicines
  where I can add/edit a specific med."* Every medicine is its own entry, so editing a specific one
  is a single tap. Replaces the two rows of one-word buttons ("Doses / Meds / Box / History /
  Places"), which needed guessing at. **Built.**
- **A medicine opens as something to read, not a form.** Name, strength on its own line, which doses
  it is in and how many pills, reference thumbnails that expand full size, and the full prescription
  folded away: prescribing doctor, directions verbatim, written date, day supply, refills,
  valid-until, and the imported line character for character. *"I should also be able to expand a
  full prescription showing all details including perscribing dr and any instructions display
  thumbnails of the reference images that expand to full size."* **Built.**
- **A medicine list shows dosage.** *"add a list of medicines and dosage (mg)."* **Built.**
- **One continuous setup wizard.** *"just start a wizard and walk the user thru the setup, all
  scripts, verify meds and dose times, add images, set up home and any other needed configs alarm
  sound, permissions etc."* Every step now runs **inside** setup rather than sending the user out to
  another screen and expecting them back — that round trip was what made rotation restart the flow.
  **Built.**
- **"Get Dosed" is the last button of the wizard,** not a mid-flow one. **Built.**
- **Portrait only, and rotation must not restart the wizard.** *"even though screen rotation is off
  the app is rotating with screen position. when it rotates the wizard restarts with pdf import."*
  **Built.**
- **Import is reachable from a menu after the first import,** not pinned to the main flow forever.
  *"things like import pdf should be accessible via menu dialog after meds have been imported."*
  **Built.**

## 8. Settings, permissions and branding

- **The alarm sound is configurable,** at alarm volume. Silent is deliberately **not** offered: a
  silent dose alarm is the failure the app exists to prevent. Changing it rebuilds the notification
  channel under a new id, because Android ignores a sound change on an existing channel. **Built.**
- **Do Not Disturb is overridden** and the app must be able to run at any time. *"we need to
  override do not disturb and be able to run at any time."* **Built.**
- **Permissions are asked at the step that needs them,** with a final sweep for anything still
  missing — not a block of switches up front. *"prompt for premissions when needed."* **Built.**
- **The app is Dosed,** not Pill Check. **Built.**
- **Icon:** a corner-tied drug baggie (torn corner, tied — *not* a jar) sitting on a digital scale
  whose display reads DOSED in square block font, two tablets with X-eyed smiley faces, no wings,
  enlarged so it reads at launcher size. Indigo `#343B8C`. **Built.**

## 9. Data and storage

- **Room schema is at version 2.** Migration 1→2 adds `prescriber`, `instructions`, `sourceLine`,
  `prescribedOn`, `daySupply`, `refills`, `endsOn` to `medications`. Written as a real migration, not
  a destructive fallback — the rows it would drop are someone's medicines and their reference
  photographs. **Verified on-device** by staging a v1 database with a row and confirming it upgraded
  in place with the row intact.
- **Any future schema change needs a migration, not a reinstall.**

## 10. Working process (how the user wants this done)

- **Do the device work directly** — build, install, read logcat. *"I want you to do the device work
  directly — build, install, read logcat — not hand me commands to run."*
- **Ask rather than assume.** *"do not assume. this is medication. if something isnt clear ask."*
- **Approval before implementation.** Compile the issues → discuss the solution → then build. Do not
  build, install or bump the tag without an explicit go-ahead.
- **Short responses.** *"shorten responses. I dont want to read all this."*
- **Build tags:** only a build that is actually pushed to the phone gets a number, and a number is
  never reused — including for a one-line fix re-pushed over the same build. The tag lives in
  `app/build.gradle.kts` as `releaseCandidate`; regenerate the icon badge with
  `python tools/make_launcher_icons.py rcNNN`. Currently **rc012**.
- **Batch builds.** Accumulate changes; build and push when a set of issues is addressed, not per
  change.
- **No em dashes in prose written for the user.**

## 11. Still open

- **Matching pills that lie upside down or sideways, and pills that touch.** *"doage review should be
  able to match pill which may be laying upside down or sideways. ideally it will not be necessary to
  have space between pills."* Raised, pushed back on, never ruled on. This is vision work, not a
  screen. **Open.**
- **The import review screen's title is clipped by the status bar** (seen on rc012, "6 medications
  found" cut off at the top). Likely a missing status-bar inset affecting more than that one screen.
  **Open.**
- **The splash screen renders the icon inverted** — indigo on white rather than cream on indigo.
  **Open.**
- **Checkboxes remain on the import review screen.** They were dropped from the *schedule* step as
  instructed; whether they should also go from import review was never settled. The argument for
  removing them is the "no choices" principle; the argument for keeping them is dropping a line that
  is not a medicine at all. **Open.**
- **rc012's UI was never visually walked end to end.** The build is installed and crash-free, 165
  unit tests pass, and the import step was confirmed working against the real MyChart export
  (6 medicines, correct strengths, correct split dose). Everything past the import step is unverified
  on screen.

## 12. Superseded (do not re-propose)

- Sourcing published pill images instead of user photographs → replaced by required photographs.
- Per-line checkbox approval before import → replaced by importing everything and editing afterwards.
- A setup flow made of separate navigation destinations → replaced by one self-contained wizard.
- 30-minute delay → 10 minutes.
- "Pill Check" as the product name → "Dosed".
