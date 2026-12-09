# Dosed, build specification

Version 2.2, 23 Nov 2026. Single source of truth.

## 0. What this replaces

This document supersedes all four of the following. Where any of them disagrees with this
document, this document wins. Do not consult them for behaviour, only for history.

| Document | Status |
| --- | --- |
| `Pill Check: Android App Spec` (PDF, 12 Nov) | Superseded. Two phones, Watcher role, QR pairing, Firebase relay and the proof framing are all cancelled. |
| `README.md` | Superseded as a spec. Keep it as a description of the code that exists, rewrite it once this is built. |
| `HANDOFF.md` | Superseded. Device and build instructions are reproduced in section 18. |
| `SPEC-MODIFICATIONS.md` | Folded in. Every "Built" item is restated here as behaviour, not as a change. |
| The previous implementation | Scrapped. The app is being built new from this document; section 18 says what little is worth carrying over. |

Three generations of spec had been stacked on top of each other without deleting the earlier
ones. That is why the build drifted: 14,029 lines of Kotlin across 80 files and 20 Android
permissions, while the thing the app exists to do had never been run end to end on a device.
This document is deliberately smaller than the sum of the four it replaces.

---

## 1. What the app is

One Android app, one phone, for one person taking medicines several times a day.

It does three things:

1. **Reminds** them to take a dose, at the times their prescriptions call for, and keeps
   reminding until the dose is dealt with.
2. **Makes it harder to clear that reminder without taking the pills**, by requiring a photo of
   the dose before the alarm will stop.
3. **Uses that photo to check the handful is right**, and tells a caregiver when a dose was
   missed or cleared without a passing check, so the caregiver can fix whatever is going wrong.

### What it is not

- **It is not evidence, and it proves nothing.** It cannot show a pill was swallowed. There is no
  proof, chain of custody, verification or audit language anywhere in the UI.
- **It is not a pharmacist.** The check compares pills against photos the user took of their own
  pills, so it can say "this is not the handful this dose usually is" and nothing more. **The
  prescription is the authority**, as the prescriber wrote it, and the app never contradicts it or
  asks anyone to judge it. Where a container label exists it is a convenient copy of that
  prescription, but it is not the reference: an imported prescription may never have been near a
  bottle.
- **It is not a gate.** A dose can always be cleared. See section 4.

### Why a photo at all

The app cannot stop someone taking the wrong pills, and it is worth being exact about what it does
instead. Three layers, and the point is the combination:

1. **A dose cannot be dismissed with a tap.** The camera has to open and take a picture. That alone
   turns clearing an alarm from a reflex into something deliberate, and the shortest route to a
   deliberate act is usually to go and get the pills.
2. **The picture has to be of the dose.** A photo of a countertop, or of three pills when four are
   expected, does not pass. So the capture is not a formality that any image satisfies.
3. **Clearing a failed check is visible.** The override is always there, but it sends the photo and
   the verdict to the caregiver. Nothing is blocked and nothing is hidden.

Stated as one sentence: **there is no way to clear a dose that is both effortless and invisible.**
That is the whole of it. Not enforcement, which the app deliberately does not attempt, and not
proof, which it cannot provide.

### Which error to prefer

The two mistakes are not symmetrical, and they are not even measured on the same axis.

**Per dose, a false pass is the worse error.** Saying a dose is wrong when it is right is
**recoverable**: it is visible, the person looks at the pills, and one tap clears it. Saying a dose
is right when it is wrong is **silent**. Nothing catches it, nobody is told, and the one occasion
the app existed for has gone past. So when the matcher has to err, it errs toward failing.

**In aggregate, false failures are the worse error.** An app that refuses correct doses often
enough becomes an app that gets abandoned, and an abandoned app checks nothing at all. That is the
catastrophic outcome, and it arrives quietly: nobody files a bug, they just stop using it.

So the target is **as few false passes as possible, subject to false failures staying rare enough
that the app keeps being used.** Those pull against each other and there is no setting that
dissolves the tension.

Two things follow.

- **It does not mean the check may be approximate.** The app is expected to be correct. When
  something is wrong, saying exactly what could not be matched is the correct answer, and the
  person can clear the dose regardless.
- **The acceptable rate is not fixed here**, deliberately. A number chosen before there is a photo
  corpus to measure against would be invented. It is an open item (section 20), to be settled on
  real results.

---

## 2. Principles, in priority order

1. **The alarm always stops.** At the missed cutoff a dose closes as Missed and the caregiver is
   told. A dose that can no longer be cleared cannot sound all night. This holds no matter what
   else fails.

   One bounded exception, because closing a dose out from under someone mid-photograph and texting
   "missed" while they are still holding the pills is the wrong outcome: **a capture already in
   flight is allowed to finish**, and if it passes, the dose is Taken. The grace is the capture and
   the check, which is seconds, and nothing else. It is **not** extended for the dose screen merely
   being open: someone standing there not capturing gets the dose closed, and the screen says so
   instead of the close being silent. An unbounded hold would be this invariant with a hole in it.
2. **A dose can always be cleared by the person taking it.** No state of the app, no camera
   failure, no permission revocation may leave a dose uncloseable.
3. **The camera always runs first**, for any dose that has something to photograph. There is no
   button that clears such a dose without the camera having been opened and a capture taken. It is
   the first of the three layers in "Why a photo at all", not the whole mechanism on its own. The
   two exceptions are narrow and named in section 4: a dose whose contents cannot be photographed
   at all, and a camera that cannot start.
4. **No choices.** One default path, fallbacks behind it, never a menu of equal options. Someone
   who needs this app is not thinking clearly.
5. **No information screens.** The UI explains itself. Counts, progress text and explanatory
   paragraphs are removed wherever they are not load bearing.
6. **Under 15 seconds per dose.** Friction decides whether it gets used at all. Every tap on the
   dose path has to justify itself.
7. **No gendered references** to the user or to any end user, in the UI, in code, or in comments.
   "You" in UI copy, "they" in documentation.
8. **No em dashes** in any prose written for the user.

---

## 3. The dose timeline

**Every dose time carries equal weight, and every dose gets the same window.** There is no first
dose of the day, no anchor dose and no limit on how many a prescription calls for.

**A dose can be taken for four hours either side of its time.** One number, the same for every
dose, which is a thing a person can hold in their head: a 9:00 PM dose can be taken from 5:00 PM
to 1:00 AM, and outside that there is nothing to do but wait for the next one. The four hours is
a setting (section 13), and it is the only thing in the app that decides whether a dose can be
taken. Nothing else may contradict it.

Every number below is a setting (section 13); defaults are shown.

```
T - 4 h              the window opens: the dose can be cleared from here
T                    alarm sounds: "9:00 AM, take 4 pills"
T + 10 min           alarm sounds again
every 10 min after   alarm sounds again
T + 4 h              alarm stops, dose closes as Missed, caregiver told
```

This replaces the arithmetic that used to size a window from the gaps between dose times: there
is no lead, no three quarters rule, no early window sized by the neighbour and no minimum live
window. Those bounds existed so that the windows of neighbouring doses met exactly and never
overlapped, which made it impossible for one photograph to clear two doses. **That property is
gone**, and the cost is stated here rather than discovered later.

**Two dose times less than eight hours apart have overlapping windows**, so both doses are open at
once, one handful could clear either of them, and a dose could be taken twice. Dose times that
close are **warned about when they are set, and then allowed** (section 8): the warning names the
risk in plain words and the button goes ahead anyway. A schedule the app refuses to accept is a
schedule that gets kept on paper instead.

Worked out, with the default:

| Schedule | What happens |
| --- | --- |
| 9 AM and 9 PM | Takeable 5 AM to 1 PM, and 5 PM to 1 AM. Four hours in the afternoon with nothing open. |
| Once daily | Eight hours around it, and sixteen with nothing open. |
| Four a day, 6 h apart | Every window overlaps its neighbours. Warned about at each one. |
| 9:00 and 9:40 | Both open together for nearly eight hours. Warned about loudly. |

**Between windows there is nothing to do, and Today says so.** The dose card counts down to the
next dose in the same place and at the same size, rather than offering a button that would not
work (section 14).

**The repeat is anchored to T, not to "now".** A phone asleep until 10:50 with a 9:00 dose and a
10 minute delay fires at 11:00, not 11:20.

**The 10 minute floor on the repeat is not arbitrary.** `setExactAndAllowWhileIdle` is throttled
in Doze to roughly one firing per app every nine minutes, so a shorter repeat is a number the app
cannot honour.

### Doses that fall outside the timeline

- **A dose closed as Missed and then actually taken.** History offers one tap to record it taken
  late. It is a **log correction, not a reopening**: nothing is sent, because the missed message
  already went and section 6 deliberately has no taken-late follow-up. The export shows it as
  recorded late rather than as taken on time.
- **An as-needed medicine** is logged from its own screen, with no camera and no message. There is
  no scheduled expectation to check it against, which is the whole meaning of as-needed.
- **Clearing early.** From the moment the early window opens, the dose is available from Today,
  with the same camera and the same check as at the dose time. Nothing about it is a special case.
- **Pill counts** come down **at the dose**, on Taken and on a manual review, never on Missed,
  because that is when a pill is actually consumed. Filling the organizer consumes nothing: it
  moves pills from the bottle to the box. See section 12.

### Reminder actions

The alarm is an ongoing high priority notification with no dismiss action. On Android 14 and above
a user can swipe an ongoing notification away, so its `deleteIntent` re-posts it at once.

| Action | Effect |
| --- | --- |
| Take now | Opens the camera. This is the primary action and it is what tapping the notification body does. |
| In 15 minutes | Quiet for one alert delay, then it sounds again. Repeatable until the cutoff. The label carries the real number of minutes. |
| When I get home | Shown only when away from home. Holds the alarm, which then sounds again every 4 hours while still away rather than going silent until arrival. See section 10. |
| No response | Treated as the delay. |

**The two delays are one pair and are labelled as one.** A timer and a condition: remind me in
fifteen minutes, or remind me when I get home. They used to read "Delay" and "At home", which
named neither (user, 2026-12-04). Both are also on the dose screen itself, because once the
camera is open the notification is gone and backing out was the only way to put a dose off.

### Nothing sounds that cannot be answered

Two gates, and both are about the same failure: an alarm with no right answer. At 8 AM the alarm
went off for a dose whose pills had never been photographed, so the check had nothing to compare
against and the only way out was to clear it by hand (user, 2026-12-04).

- **Nothing sounds until setup has been through once.**
- **No dose sounds while it contains a medicine with no reference photograph.** Per dose, not per
  app, so a medicine added weeks later silences only the doses it is in.

**The silence is said out loud.** Today carries a banner naming those medicines and saying that
their doses will not sound, with a way straight to the camera. A silence nobody can see is worse
than a noisy alarm, which is the whole premise of this app.

**Viewing the dose screen silences the alarm. Losing focus resumes it.** Opening the app is not
clearing the dose.

**Do Not Disturb is overridden** and the alarm plays at alarm volume. A silent dose alarm is the
failure the app exists to prevent, so silent is deliberately not an option for the alarm sound.

---

## 4. Clearing a dose

This section is normative. It is the heart of the app and it is where the previous build was
wrong.

### The rule

**The camera must capture something before a dose can clear. Once it has, the person taking the
pills can always clear the dose, whatever the check says.**

Three outcomes follow a capture:

| Outcome | What happens |
| --- | --- |
| **Check passes** | The screen says **You Dosed** and the dose closes as Taken. Camera closes. No message to anyone. The photo is discarded. |
| **Dosage Error!** | The specific problem is shown over the live preview, with the one change that would fix it. Fix what it names and take another photo. Alongside it, and from the first failure, sits **I DOSED**. |
| **I DOSED** | The screen says **You DOSED** and says it was a manual review. The dose closes as a manual review, and the photograph and what the check said go to the caregiver by themselves. See section 6. |

### Why it says I DOSED and not "I checked, these are right"

The old wording claimed something the app cannot know and the person may not have done. If the
pills were swallowed twenty minutes ago, the only way out of the camera was to claim to have
compared pills that are no longer in the hand (user, 2026-12-04). **I DOSED** says exactly what
the app has been told: these were taken, and nothing verified them.

It is also the way out for a medicine whose dosage cannot be verified at all, which is the same
sentence and therefore the same button.

**It is only for pills actually taken.** Putting a dose off is the delay, a timer or until home,
and both of those are on this screen for that reason. Clearing a dose that has not been taken is
not an escape hatch, it is a false record.

There is no retake quota before the override appears. Making someone fight the camera twice
before letting them out is that recoverable cost charged twice over.

**Those three phrases are the wording, not a paraphrase of it.** A pass reads **You Dosed**, a
failure reads **Dosage Error!**, and the override button reads **I checked, these are
right**. The override is written in the person's own voice because it is an assertion, not a skip:
a button that says only "anyway" reads as a way past the check, where this one says what the person
is vouching for. Where this document names one of the three it uses these words, and the UI uses no
others.

### Both paths end on You Dosed

A manual review is a dose taken: the person looked at the pills and said they were right. So it
ends where a passed check ends, on **You Dosed**, with a line saying it was a manual review and
who was told. It waits to be dismissed rather than vanishing after a second and a half, because
unlike a pass it has something to say.

**It is called a manual review, not "cleared by hand".** Cleared sounds like a failure was waved
through, when what happened is that a person checked. That is the wording on Today, in History, in
the pill box and in the exported log. The stored status name is unchanged, because it is written
into dose logs that already exist and renaming it would make them unreadable.

In History a manual review is picked out in the caution colour rather than the colour of a missed
dose. A missed dose is the failure; this is a dose taken.

### Why the override and the audit are one feature

The caregiver is not checking the dose. The caregiver is being told that something needs fixing,
so that whatever is actually wrong (a changed prescription, a refill that looks different, a pill
being split, a medicine that ran out) gets corrected. That is why the image goes with the message.

**The override does not lower the bar for the check.** The app is expected to be correct. The
override is there so nobody is ever trapped by the app, not to excuse the app being wrong. A
person tapping the override regularly is a defect to fix, and the caregiver's messages are how
that defect becomes visible.

### A dose with nothing to photograph

A dose whose contents the user has all put in the "no image" group (section 5) has nothing to
capture. It clears with a plain **Taken**: no camera, and no message to anyone, because the app did
everything it was asked to. Be clear eyed about this. For that dose the app is a reminder and
nothing more, and the friction is gone. That is the consequence of a choice they made per medicine,
and they can reverse it with one drag.

### The one escape hatch

If the camera cannot start at all (permission revoked, hardware busy, CameraX fails to bind), the
dose screen shows **I DOSED** with no capture, and the text to the caregiver
says so: "9:00 PM cleared, no photo, camera unavailable." Principle 2 outranks principle 3. This
path must exist and must be tested by revoking the camera permission with a dose live.

### What was removed

- "Log anyway with a reason" and its reason picker. The override needs no reason; the image is
  the reason.
- "Log partial dose" as a distinct outcome. An unfilled expectation is something being wrong, and
  the override covers it. One close path, not three.
- The two-failures-then-text rule. Every override texts, immediately.
- The former invariant "dose photos are never stored, there is deliberately no code path that
  could write one". It is cancelled. The photo store has exactly one write path, reachable only
  from the override, and a dose that passes still writes nothing.

---

## 5. The check

### What it answers

"Is this the right handful for this dose, and is there anything here that should not be?"

### The rule

**Match pills against what the dose expects. When every expectation is matched exactly, the dose is
done. Anything else is something being wrong.**

"Exactly" cuts both ways. Fewer matches than expected is a skipped pill. **More matches than
expected is a failure too**, because the realistic error is not a foreign pill appearing, it is one
medicine being taken twice while another is skipped. Overcount is a failure state, not a rounding
problem.

What is **not** part of the verdict is counting the objects in the photo as a number in its own
right. Matches per medicine are counted, because matching is the reliable operation. The pile is not
counted, because that number cannot be trusted and an ambiguous one gives the user no advice beyond
what every other failure already gives.

**The precise form of that rule, because elimination needs a measurement of the pile:** no number
measured from the pile may ever *create* a failure. It may only *close* one. Unaccounted-for area is
allowed to satisfy an expectation; it is never allowed to raise a complaint. That is what keeps
"the pile is not counted" and "elimination fills an expectation" from contradicting each other, and
it is not a convenience: a complaint inferred from something nobody can see is a failure invented
out of noise, and inventing failures is how an app gets abandoned.

**The limit this accepts, stated rather than discovered: a pill completely hidden under another
cannot be caught.** Nothing can see it, and the rule above forbids inferring a complaint from area
alone. The realistic error is pills visible on the counter in the wrong number, which is caught.

### Match the pile

**The app is incalculably more useful if it can read a pile, so it tries.** Requiring separated
pills pushes the work onto the user at the moment they are least able to do it, and a handful of
pills on a counter or in a palm is a pile by default, not an edge case.

The design follows from which error is actually likely. A pill from outside the enrolled set
slipping in is rare. One medicine taken twice while another is skipped is not. So:

> **Be generous about identity. Be strict about quantity.**

- **A partial view is a match.** A pill mostly covered by another is matched if what can be seen is
  consistent with an expected medicine. It does not have to be the best match in the enrolled set,
  only a plausible one for something this dose expects.
- **Overlap is not a reason to retake.** A known pill sitting on top of one that mostly matches an
  expectation is enough to call both.
- **The expectation is a strong prior**, not an answer to be verified. What the dose contains says
  what to look for, and that is what makes a pile tractable at all.
- **Elimination closes the remainder**, under the boundary below.
- **Quantity is where the strictness lives.** A second Metformin where one is expected is a failure
  even though both matched confidently. That is the point.

The generosity is affordable precisely because quantity is strict. Being lenient about *what* a
half-hidden pill is cannot hide the error that actually happens, which is *how many*.

### Two verdicts

| Verdict | Condition | Screen |
| --- | --- | --- |
| **You Dosed** | Every expected medicine matched, in the quantity expected, and nothing present that is not expected | Dose closes. No message to anyone. |
| **Dosage Error!** | Anything else | What could not be matched, by name where there is a name, and the one change that would fix it. Retake, and **I DOSED**. |

There is no third verdict. A definite problem and an unreadable photo put the user in the same
place, looking at the pills and deciding whether to fix them or clear the dose, so giving those two
different names is the app narrating its own internals.

### Elimination fills an expectation

**If the app can name the pills it could not match individually, it has already matched them.**
Naming them is only possible because everything else was matched and those are what the expected set
has left. That is identification by elimination, and it fills the expectation.

**One boundary, and it matters.** Elimination applies only to a pill the matcher could not
*attempt*: occluded, cut off at the edge, soft-focused in that one spot. A pill that was attempted
and matched **nothing** in the enrolled set is an unknown, not a remainder, and elimination may
never absorb it. Without that boundary, two pills out of the wrong bottle would pass as "the two
that must be Metformin and Lisinopril", which is the exact thing the check exists to catch.

> The 9 PM dose expects Metformin 1, Lisinopril 1, Atorvastatin 2. Two pills match Atorvastatin. Two
> more overlap and neither matches individually, but Metformin and Lisinopril are the only
> expectations left, and there is enough unaccounted-for material for them. Both expectations are
> filled. **You Dosed.** Nothing is shown and nothing is sent.

This is not a loosening of the check: the boundary above is what stops it becoming one. It is
where most of the false failures were going to come from.

### Catching what should not be there

Three cases, in the order they are actually likely.

1. **Too many of something.** The dominant real error. A medicine matched more times than the dose
   expects is a failure, named outright: **"Metformin dosage exceeded: 2, 1 expected."**
2. **A medicine that belongs to another dose.** Matching runs against the **whole enrolled set**,
   not just this dose's expectations. It costs nothing extra and it produces the most useful
   sentence in the app: **"Metformin is not in the 9 PM dose."** That tells the user what to put
   back and where it belongs, which is more than any other error message manages.
3. **Something enrolled nowhere.** Material that no match and no elimination accounts for reads as
   **"Unidentified item."**, and then **"Please remove it and try again."** Least likely of
   the three, and the loosest wording, because identifying an unknown object is a different and much
   harder problem: the sentence claims no count and no identity, only that something is there and
   what to do about it.

### Not getting the user stuck

The failure to design against is a person who cannot get the app to match and gives up on it.

- **Say the same thing as often as it is true.** If the pills are still overlapping, the message is
  still that they are overlapping. Inventing new wording to avoid repeating itself would be the app
  lying about what it sees.
- **A repeated failure is the app's problem, not the user's.** After the **same** failure three
  times in a row (configurable, section 13), stop coaching and change what the screen offers: say
  the dose can be cleared by hand, promote **I DOSED**, and show
  **Call <caregiver>**.
- **The button says "Call" and then the caregiver's name**, taken from what was saved in setup,
  never the word "caregiver". Someone
  who has failed three photos in a row does not need a role title. It opens the dialer with the
  number already in it, through `ACTION_DIAL`, so it needs no permission and they press call
  themselves. It also sits in the menu permanently, not only after a failure.
- **The override is on screen from the first failure**, never behind a retake quota.
- **Never loop silently.** Nothing re-photographs by itself: the next photograph is a press, so
  the same bad frame cannot be checked and failed over and over.

### Requirements

- **Identify pills against the enrolled set**, which is small and closed, typically five to ten
  medicines. This is a nearest neighbour problem over a handful of classes, not open world
  recognition.
- **Match per medicine, in the quantity expected.** Two Atorvastatin means two matches, not one
  match and a count.
**A dosage error outranks a photo error on sight.** The two are not the same severity and the
screen does not treat them as though they were: **Dosage Error!** is a filled red band, white on
red, full width, with the sentence under it at heading size. **Photo Error!** is amber text, flat
and quieter, because the phone being unable to take a readable picture is not an accusation about
the pills. **Setup Needed** is quieter still.

**The caregiver is offered from the first dosage error.** It used to appear only after the same
failure three times running. The point of a named person is that somebody who is confused can ask
for help, and being confused does not take three attempts. Two buttons, side by side:

- **Call <name>**, which needs no permission and has always been there.
- **Send photo**, which opens the phone's own messaging app with the caregiver's number, what the
  check said, and the photograph of what is actually in the hand. Showing is easier than saying
  when the question is which pill is which.

**The photo is handed over, not sent behind their back.** The message opens filled in and the
person taps send, so they see exactly what leaves the phone. A background MMS send that fails
silently is the opposite of asking for help, and the queued caregiver texts (section 6) carry
their words without the picture for that reason.

**The register is flat and it is an error, not a conversation.** A failure is headed **Dosage
Error!** when the pills are wrong, **Photo Error!** when the camera could not produce something
readable, and **Setup Needed** when the app has not been given reference photographs yet. The
sentence under it states the fault and then instructs: "Metformin dosage exceeded: 2, 1 expected.
Please check your dosage and try again." Wording that softens it reads as a glitch in the app
rather than as the wrong pills in a hand (user, 2026-11-30).

- **Name what is missing.** "Metformin missing." "Atorvastatin dosage short: 1 of 2." Never "a
  pill is missing". Counting *matches* is fine, because matching is the reliable operation. Counting
  pills in the photo is not.
- **Every failure names the one change that would fix it**, in the same breath as the problem. An
  overcount is followed by "Please check your dosage and try again.", an unaccounted-for object
  by "Please remove it and try again.", a dark frame
  by the one thing to change about the light. A message that states only what is wrong leaves the
  person holding pills and guessing, which is how an app gets abandoned. The single exception is the
  repeated-failure escalation below, which stops coaching on purpose: advice that has not worked
  three times running is not worth a fourth airing.
- **Too many is as wrong as too few.** An overcount is never rounded away.
- **The background is irrelevant.** The dose screen never instructs the user to find a particular
  surface, use their palm, or space the pills out. Pills may touch, lie face down, or sit on a
  patterned counter.
- **Pills touching is normal.** Use the expectation as a prior when splitting a merged region. The
  expectation is a prior for matching, never a number to be verified. Note the trap the old build
  hit here: a "pills are touching" heuristic fired on a lone capsule, because one elongated blob
  looks like two tablets stuck together. It needs the expected count and a circularity threshold
  taken from real numbers, not a shape rule on its own.
- **Face down is normal.** Reference capture stores the face that a pill shows whichever way up
  it lands: one photograph where both sides look alike, both where they do not (section 9).
- **Lookalikes are named as a group.** Two medicines the matcher cannot separate are checked by
  combined count, and a miss reads "one of Metformin or Lisinopril is missing". The lookalike
  warning is stated once on the medicine, never at dose time, and it says what it means for the
  person rather than what it means for the matcher: "This and Lisinopril 10 mg look the same in a
  photo. At dose time Dosed counts the two together, so it will catch one of them missing, but not
  one taken in place of the other. Check those two by eye." A limitation stated without the thing
  to do about it is one nobody can act on.
- **A real limit is reported as a limit.** A white tablet on a white counter cannot be found. Say
  what is wrong, give the one change that would fix it, and let the override take it. Do not hide
  it and do not loop on it.
- **Target under 3 seconds** on the Moto G 2026.

### Medicines the camera cannot check

**Which medicines are verified is the user's decision, per medicine, and the app never overrides
it.** The dosage form is a hint for the default and nothing more. An inhaler can be verified if
they choose to photograph the inhaler; an individually measured liquid probably should be; a patch
depends on where it goes. The app is in no position to rule on any of that.

So the dose's contents are split into two groups and the user puts each medicine in the right one,
dragging between them like dose times (section 8):

| Group | In the check |
| --- | --- |
| **Needs an image** | Matched. This group is the expectation the check runs against. |
| **No image** | Listed on the dose screen as a line to read. Not checked. |

- **The default is needs-an-image, including for an unknown form.** Asking for the photo is the
  safer error, and it is one drag to change.
- **Only the first group forms the expectation.** A medicine in the second group can never make a
  check fail, and its absence from the photo is not an unfilled expectation.
- **The dose screen names the second group**, under the pills: "also take: Ventolin, 2 puffs".
- **A dose where the user has put everything in the no-image group** has nothing to capture, so it
  clears with a plain Taken and sends nothing. That is a configuration they chose, not a judgement
  the app made about inhalers.

### Pipeline order

Exposure and glare, then blur, then find candidate regions, then match each region against the
enrolled set, then fill expectations by match and then by elimination, then check quantities in both
directions, then look for anything left over.

With nothing enrolled there is nothing to match against, so the check cannot run and the dose screen
says so and offers the override. Reference photos are required for any medicine in a dose
(section 9), so that is a transient state during setup, not a mode to support.

### Matching mechanics

Starting values. **Every number here is a starting point, not a finding**, for the reason given
under Models: the old build's thresholds were never validated against a real embedder. Numbers
marked *carried* came from the old implementation; the rest are new and chosen to be re-tuned.

**One region's features.** Four scale-free terms, plus one ratio used separately:

| Feature | What it is |
| --- | --- |
| Embedding | The embedder's vector for the crop, L2-normalised. Compared by cosine distance. |
| Colour | Normalised Lab histogram. Compared by histogram distance. Weighted high, because a phone photo reads colour far more reliably than an imprint. |
| Aspect ratio | Short side / long side. 1.0 round, about 0.4 a capsule. |
| Circularity | 4πA/P². 1.0 a circle. |
| Size ratio | Long axis **as a fraction of the largest region in frame**. Not part of the distance: see below. |

**No imprint OCR.** On a small white tablet an imprint is a few pixels tall, so reading it is a
coin flip. It is not attempted and nothing depends on it.

### Size, checked last and against a card

Size used to be absent, and the reason given was that there was no scale at either end: a
reference photograph was one pill on a dark surface at an unknown distance. The consequence was
stated here plainly, that two medicines identical in colour and shape but different in size could
not be told apart, and so was the remedy if it ever proved too coarse, **a known object in the
reference shot**. It proved too coarse. A 10 mg and a 20 mg of the same drug are routinely the
same colour and the same shape, and taking the wrong one of those is not a cosmetic failure
(user, 2026-12-04).

So something of known size goes in the reference photograph. **ISO/IEC 7810 ID-1 is 85.60 mm by
53.98 mm everywhere in the world**: a credit, bank, loyalty or library card all measure the same,
so a card needs no telling.

**A US quarter, dime, nickel or penny will do instead** (user, 2026-12-04). Not everybody has a
card at the kitchen table and a coin is in every pocket. What a coin lacks is the card's one useful
property, since coins differ by country and denomination, so the person supplies it. Nothing
guesses between them: a quarter read as a nickel scales every pill by 1.14, and a wrong scale
passes a wrong pill in silence.

**It is not a setting** (user, 2026-12-04). A setting is chosen once, in another part of the app,
and then forgotten, and somebody who picked "quarter" in March and reaches for a card in April
gets a camera that will not fire and a screen that cannot say why. So **it is asked on the screen
that opens the camera**, and the walkthrough keeps the shape it had: the gather screen says a card
or coin is one of the things to fetch, the screen after it asks which one they picked up, and the
camera opens on the one they named (user, 2026-12-05). The answer is given while the thing is in
their hand, which is the one moment it is reliable, and it is given again next time rather than
remembered wrongly.

**It is asked as intent, not as identification** (user, 2026-12-05). "What are you using for size
reference?", answered before the camera opens, rather than "which coin is this?" asked of a frame.
The app cannot identify a coin and never claims to: the answer is what the person is about to do,
and the camera then goes looking for what they said.

| On the chip | | |
| --- | --- | --- |
| **Magnetic Stripe Card (or similar)** | 85.60 mm long | The most accurate, because it is the biggest thing in the frame and an edge found two pixels out matters least. It names the shape rather than the account: a loyalty, hotel-key or library card is the same card to this. |
| **Quarter** | 24.26 mm | |
| **Dime** | 17.91 mm | |
| **Nickel** | 21.21 mm | |
| **Penny** | 19.05 mm | The one that is not grey, and the reason the colour test takes the choice as well as the size. |

A coin is harder to find than a card for one reason: **a coin is the same shape as a tablet.** A
card is a flat rectangle and nothing else in a reference photograph is, so finding it is a shape
question; a disc beside a disc is not. So `CoinScale` leans on the two things that do separate
them. The person said a coin is there, and which one. And a coin is **metal**: struck nickel and
cupronickel sit near zero in Lab a and b and in the middle of the lightness range, where a white
tablet is far lighter and a coloured one is far off the grey axis.

**A cent is the exception, and it is why the colour test takes the choice too.** A penny is
copper-plated zinc: warm, both a and b positive, chroma well clear of the grey the other coins
have to sit in, and darker than a white tablet. Widening the grey band far enough to admit it
would start admitting brown tablets, so the band is not widened: the copper band is used only when
the person said penny, and the grey band only when they said one of the other three. A penny
offered as a quarter is not found, and a quarter offered as a penny is not found either, which is
what keeps the two scales apart (`CoinScaleTest`). Where it is not sure it reports nothing, and
the screen says the sizes were not checked. At a hand's width
of framing the card is about a thousand pixels long, so an edge found two pixels out is a fifth of
a percent of scale error, far finer than the gap between two pill sizes. A coin is a quarter of
that length, so the same two pixels are four times the error, which is the price of the
convenience and is still inside the 8% tolerance below.

**It has to be lying flat. It does not have to be square to the frame** (user, 2026-12-04). Nobody
lines a card up with the edges of a photograph, and the first real frame had it at about twenty
degrees, where the axis-aligned box round it is half as big again as the card, reports the wrong
ratio and is half empty: the card was not a card, the gate waited for one forever and the shutter
never fired. The shape is measured on the card's own rectangle now, at whatever angle it is lying
(`OrientedBox`: convex hull, then rotating calipers), and how full that rectangle is is measured on
the card's outline rather than on its lit pixels, because a bank card has dark print and a dark
strip across it that are below the foreground threshold and leave holes. A disc still fills only
π/4 of its own rectangle, so a pill is still not a card. Flat is still required: a card tilted away
from the camera is a trapezium foreshortened by an unknown amount, it does not fill its own
rectangle, and `CardScale` reports nothing rather than report a wrong scale.

The pill's width and length in millimetres are then stored on its reference row. Nothing on the
card is read, kept or sent.

**At dose time the pills measure each other.** Nobody cares how many millimetres across a
levetiracetam is; what has to hold is that it is the right size next to the lamotrigine beside it.
A pill matched to a reference of known size implies a scale for the whole photograph, the
reference's length over the pill's length in pixels, and every pill in one frame was photographed
at one distance, so they must all imply the same scale. Two that disagree by more than the
tolerance mean at least one is not the pill it was matched to. No card is needed for that. A card
in the frame covers the case the pile cannot: a dose of one pill has nothing to be measured
against.

| | |
| --- | --- |
| **Order** | Shape, then size, then colour (below). Size is no longer a check run after identity is settled; between two pills of one shape it is what settles it. |
| **Tolerance** | Against a ruler in the frame, 8% of the pill's length or 0.5 mm, whichever is larger. Against the other pills, **15%**: that measurement carries two pills' segmentation error instead of one, and the two are not the same height off the table, so a thick tablet sits nearer the lens and photographs larger than its footprint. Measured rather than guessed: on the dose below the correct reading came to 7.6% and 8.2% across two shots and the nearest wrong one to 32% and 34%. |
| **A disagreement fails the dose** | The one place the preference for recall is inverted. A false failure costs one tap on I DOSED; a false pass on a 20 mg that should have been a 10 mg is silent, and an overdose is not recoverable. |
| **No scale at all** | Reported, never treated as a pass: the screen says the sizes were not checked. |
| **Touching pills** | A blob reported as several regions has one bounding box between them, so none of them is a measurement and all of them are skipped. |
| **Unmeasured medicine** | A reference taken before there was a ruler in the frame has no size on record. It no longer counts as a reference at all: the walkthrough asks for that medicine again, and its own screen says so and offers a retake. New ones cannot happen, because a photograph with no ruler found in it is refused at the camera rather than stored (section 9). |
| **The card is not a pill** | It is in the frame on purpose, so everything that treats a region as a pill filters it out first: `CaptureGate.pills`. The card is pale, solid and usually the largest object there, so "the biggest region" was the card. That region is what a reference is described from and what the dose check counts, so unfiltered it would have enrolled a descriptor of a bank card and counted it as a pill at every dose. |
| **Nothing on the card is a pill either** | A card is not one flat colour: its printing, its chip and the shine along it are separate pieces, each about the size of a tablet. On the second frame off the phone the chip and a letter of the printing counted as two pills beside the one real one (user, 2026-12-04), which at dose time is two pills nobody took. A piece whose middle falls inside the card's outline belongs to the card. The outline, not the box: a card lying at an angle has the pill beside it inside its box as well. |

#### Shape, then size, then colour

The order is the user's, and it came from a dose on a kitchen table (user, 2026-12-07). Three
tablets were photographed one at a time beside a nickel and then together: a big white oval at
24.4 x 11.9 mm, a white caplet at 22.8 x 10.1 mm, and a small yellow round one at 8.5 mm. Mean
colour put **both** white tablets nearest the caplet's reference. Size told them apart, and size
was the one thing not being asked.

What was running until then: with no embedder on the phone, and there is none, `Distance` falls
to its fallback branch and renormalises what is left, so every match was decided by colour 72%,
shape 28%, size 0%.

1. **Shape rules candidates out.** A medicine whose reference outline is not this pill's outline
   is struck from the list and takes no further part. Nothing is scored; a candidate survives or
   it does not. Shape goes first because it is the one answer a phone gets right in bad light.
   The gate is an aspect ratio within **0.18**, which is wide on purpose: its failure mode is
   striking out the right medicine, and that ends as a correct dose reported wrong.
2. **Size decides between the survivors.** A dose photograph has no ruler in it, so there is no
   scale until the pills are named, and naming them is the question. Every pairing of a region
   with a medicine of known size proposes a scale for the whole frame, and the proposal that
   leaves every region nearest a size it could actually be is the one the frame was taken at.
   Size settles a region only when its best candidate is **1.4x** clear of the next, because the
   ratio is the stable quantity: across two shots taken a second apart the correct reading stayed
   about four times clear while its own error moved by a point and a half.
3. **Colour breaks the ties size cannot**, and is the whole answer for a medicine whose reference
   was photographed without a ruler, which is the old path unchanged.

**Both sides of the pill, not just the long one.** The two white tablets differ by 7% along their
length and 18% across their width, and the check used to throw the width away.

**The outline is the pill's own box, not the upright one around it.** A caplet lying at 45 degrees
fills an upright box nearly square, which reads as a round tablet, and with shape as a gate that
would strike out the medicine it actually is. `Descriptor.aspect` is the oriented box's.

**A size that agrees is acceptance in its own right.** Colour does not get to veto a measurement
that holds; it is the signal that got this pair wrong. The confident-match threshold still gates
the colour path, where it is the only thing there is.

The ratio between regions within one frame remains what it was, a tiebreaker that is not part of
the distance.

**Distance** is now the colour stage and nothing else, asked last and only on what shape and size
left standing. Its weights are unchanged, the embedder's share still reserved for a model that is
not on the phone:

| Term | Weight |
| --- | --- |
| Embedding | 0.61 |
| Colour | 0.28 |
| Aspect ratio | 0.07 |
| Circularity | 0.04 |

Distance to a medicine is the **best** distance across all of that medicine's reference photos,
since either face may be the one showing, and since a medicine may have more than one shape.

**A medicine can have several shapes.** Supplements are sold as a mixture in one tub, tablets and
softgels together, or two sizes of gummy, and a pill that fails because it is the other shape in
the same bottle is a false failure every single day (user, 2026-12-04). Shapes are numbered from
0; the walkthrough only ever asks for shape 0, and further shapes are added from the medicine's
own screen. Any shape matching passes. A medicine whose shapes are different sizes has no single
size, so it is not size checked rather than being checked against the wrong one.

**Thresholds.**

| Threshold | Value | Meaning |
| --- | --- | --- |
| Confident match | **0.34** *(carried)* | At or below this, the region is that medicine. |
| Plausible match | **0.50** *(new)* | Used **only** for a region the matcher could not properly attempt, and **only** against medicines this dose expects. This is where "generous about identity" actually lives. |
| Lookalike | **0.12** *(carried)* | Two medicines whose references are this close cannot be separated. Group them. |

**Ambiguity stops being a verdict.** The old build treated a best and runner-up within 0.06 as "not
identified confidently", which produced a retake. Under elimination that is usually harmless: if
both candidates are medicines this dose expects, the remainder closes either way and the dose
passes. Ambiguity only matters when it **straddles the expected / not-expected line**, and only then
does it become something wrong. Do not inherit the old margin as a general gate.

**Then, in order:**

1. **Fill by match.** Assign each confidently matched region to its medicine, against the whole
   enrolled set rather than just this dose, so a medicine from another dose is named.
2. **Fill by elimination.** For regions the matcher could not attempt, and expectations still
   unfilled: if the unattempted regions are each a plausible match for what remains and the counts
   close exactly, fill them. A region that **was** attempted and matched nothing is an unknown and
   elimination may never absorb it.

   **The ruler for "enough unaccounted-for material" is the frame itself**, because there is no
   absolute scale at either end. Take the median area of the regions that *did* match in this
   frame, and measure the unaccounted-for area against that. With nothing matched there is no
   ruler, so elimination cannot run, which costs nothing: a frame where nothing matched is failing
   anyway. Per the rule in section 5, this measurement may only fill an expectation and may never
   raise a complaint.
3. **Check quantity in both directions.** Fewer matches than expected is a shortfall, named. More
   is an overcount, named. Both are failures.
4. **Look for anything left over.** Region area that no match and no elimination accounts for, above
   the minimum region size, reads as "something extra".
5. **Let the signature lower a complaint, never raise one.** See The learned signature.

**Gates before any of it**: the lit part of the frame at luma **90** or more, no more than **10%**
clipped highlights, Laplacian variance at least **110** over the lit pixels. Exposure is checked
**first**, because finding the pills needs light and the old build reported "can't see the
medicines" for a frame that was simply too dark.

**The light is measured on the subject, not the frame** (user, 2026-12-04). It was the mean luma of
the whole frame, at least 45, which is a measurement this app's own instructions break: a pill goes
on a **dark** surface, so the surface is most of the frame and holds the mean down however well lit
the pill is. A pill and a card on a real black background reported too little light and never
fired. Sharpness had the same fault from the other end, since a flat black field has no edges in it
and could drag a sharp pill under the variance threshold. So the light is read at the **top 1%** of
the luma histogram, and the variance is taken only over pixels above half that, which between them
are the pill and the card: the two things that have to be lit and in focus. One percent rather than
five because the subject can be small, and a percentile rather than the maximum so a single
specular highlight cannot pass a dark frame on its own.

**Finding regions**: keep regions between **0.15%** and **25%** of frame area, aspect ratio above
**0.18**. Treat a region as two touching pills when it is **1.9×** the expected single-pill area
**and** its circularity is below **0.70**. Both conditions are needed: on area alone a lone capsule
reads as two tablets stuck together, which the old build got wrong.

**How far from the background a pixel has to be is found in the frame, not fixed at ΔE 18**
(user, 2026-12-04). A fixed 18 assumes the surface is plain, and a real one is not: the first
photograph this was ever run on, a tablet and a card on a dark leather chair, put **68% of the
frame** over that line, and the chair, the card and the pill came back as one blob covering two
thirds of the picture, which was then thrown away for being bigger than a quarter of the frame.
The segmenter found nothing at all, and the camera waited for a pill lying right in front of it.
So the threshold is Otsu's method over the histogram of distances from the background colour, with
18 as the floor so an empty frame cannot produce a hair trigger, and the pass is repeated on what
is left while more than **30%** of the frame is still foreground. On that photograph the threshold
comes out at 61 and the foreground at 18%: the card and the tablet, separately.

**A pill broken by its own markings is put back together.** That threshold lands above the
printing on a tablet, because black ink on a white pill is further from the pill than the dark
surface the pill is lying on. So a printed tablet arrives with a hole in it and a scored one
arrives in two halves, which is wrong twice over: the shape is no longer the pill's, and **a
scored tablet counts as two pills at every dose**. Pieces are joined when they nearly fill the
outline round the pair (**0.88**), which is what pieces of one object do and what two pills lying
side by side do not: the hull round two separate discs carries two empty wedges and fills about
0.84. A piece that is already a flat rectangle is left alone, because the card is not a broken
pill and taking its printing in tilts its rectangle until it no longer measures as a card.

### The second opinion

**The local matcher decides. A cloud model is consulted only when the local matcher says
something is wrong, and only to clear or correct that failure.**

The reason this exists: on the homeCheck project, local matching alone was not enough and cloud
vision is what made per-image matching actually work. The reason it is not the primary path: a dose
alarm at 9 PM must work with no signal, and this app is useless if a check depends on connectivity.
Consulting the cloud only on failure gets most of the accuracy for a handful of calls a week rather
than two a day, and it keeps photos on the phone for every dose that passes.

**The rules, and the first one is the one that protects the user:**

1. **It never blocks, and not by being fast.** The local verdict is shown **immediately**, with
   the override on it, and the call runs behind it. If an answer comes back and clears the dose,
   the screen updates and the dose closes; if it refines the message, the message changes. The
   timeout (default 30 s, configurable) only bounds how long the answer may still arrive, and it
   is cancelled the moment the user retakes or overrides. No connectivity means no call at all and
   no mention of it. Nobody ever waits on a network while holding their pills, which is why a
   three second deadline was the wrong shape for this: it made the user wait a little **and** threw
   away answers that were nearly there.
2. **It is asked only on a local failure.** A passing dose is never uploaded and never queried.
3. **It may clear a failure or correct what the failure says.** "Metformin missing" becoming
   "that is Metformin, but there are two of them" is a refinement and is allowed. It can never
   *create* a failure, for the simple reason that it is never asked about a dose that passed.
4. **Override outranks it.** The override stays on screen throughout, including while a call is in
   flight.
5. **It can be switched off** in Settings, default on. A feature that reaches the network and
   cannot be turned off is not acceptable, even at the cost of one more setting.

**What is sent:** the dose photo, the expectation as text (each expected medicine's name, strength
and the colour and shape read off its own references), and the local verdict. Reference photographs
are sent only for medicines actually in dispute, never the whole enrolled set, because a dozen
images per call is a different product.

**What this changes elsewhere, and it has to be said plainly:**

- `INTERNET` and `ACCESS_NETWORK_STATE` come back (section 17).
- **A dose photo leaves the phone when the local check fails**, and only then. Every dose that
  passes is still checked and discarded entirely on the device.
- There is one case where a photo leaves the phone and the caregiver is told nothing: a failure the
  cloud clears. That is the feature working, and it is worth knowing it is the trade.
- An API key ships in the app. It goes in `local.properties`, which is gitignored, and reaches the
  code through `BuildConfig`. It is never logged, never exported, never in a crash report, and it
  is **rotated before any build that leaves the developer's own device**.

**It does not lower the bar for the local matcher.** It is consulted on failures, so a weak local
matcher means more calls, more latency and more cost, not fewer problems. The embedder model is
still required (see Models), and the thresholds are still tuned against the corpus.

### The learned signature, and its limit

A per-dose signature learns what that dose's handful normally looks like: an order-invariant
descriptor from the mean embedding, mean colour histogram, sorted size ratios, shape spread and
count, kept as a running mean and variance so no past photo or feature vector is retained.

It is the only thing that helps with indistinguishable white tablets, and it is **demoted** on
purpose. It may **lower** a complaint, turning "something extra" into a pass when the ensemble
matches what this dose always looks like. It may never **raise** one, and it may never fill an
expectation. It stays for the white tablet case and is demoted because it cannot name anything, and
naming is what the user needs.

A changed dose resets its signature: the learned handful described the old prescription, so
comparing against it afterwards is comparing against something that no longer exists.

### Models, and reading the old implementation

Two TFLite assets, and they are **completely different propositions**. The old build shipped
neither, which is the single most consequential thing it left undone.

**`pill_embedder.tflite` is required for any build that goes on the phone.** It is a generic
image embedder, MobileNet class, taken off MediaPipe's model zoo. It is **not trained on pills and
does not need to be**: it turns a cropped pill into a vector, and what makes it a pill classifier
is the user's own reference photographs. Nearest neighbour against their enrollment *is* the
training, which is why this is a closed-set problem over five to ten classes rather than open world
recognition. Bundle it as an app asset rather than a download, because a sideloaded APK may run on
a phone that never sees the Play Store. A few MB against the 42 MB of MediaPipe native libraries
already in the APK is not a cost worth thinking about.

**`pill_detector.tflite` is not needed, and will not be trained.** Finding pills in a frame is the
part that would want a model trained on a public pill-image dataset. Colour and contour
segmentation covers it, and training one is out of scope.

**The distinction that got lost last time.** Both assets are optional **at runtime**: the app must
not crash or refuse to work when they are absent, and the camera screen says which path answered.
The embedder is not optional **for a build that goes on the phone**. It carries most of the
matching distance (see **Matching mechanics**), and without it that weight falls to a coarse
Lab-histogram and edge-orientation descriptor that cannot separate two white round tablets. A build
tested without the model is a test of the fallback, and any conclusion drawn from it is not about
this design.

**Consequence for every threshold in this section: they are starting points, not findings.** The
old build's numbers were never validated against a real embedder, because there was never one on
the phone. Expect to re-tune them once there is.

The old implementation's `vision/` package (quality gate, segmenter, histogram embedder, matcher,
signature, auto-capture gate) is **worth reading before writing this**, because its primitives and
their tests encode real failures found on a device. It is not worth porting: its verdict model is
the one this section replaces, and it would come along with the code. Three of its findings are
worth keeping whatever the new code looks like:

- **Exposure is checked before anything else.** The old gate reported "can't see the medicines" for
  a frame that was simply too dark, because finding them needs light.
- **Auto capture must wait for the picture to actually change** before re-arming, or a motionless
  phone fires twice at the same bad frame.
- **CameraX may refuse to bind preview, still capture and frame analysis together** on budget
  hardware. If analysis has to be dropped, analyse the preview stream directly rather than running
  a separate analysis stream, and never fall back silently.

OpenCV is not a dependency. The old build implemented Laplacian variance, exposure, Lab conversion,
dominant-colour background estimation, connected components and a projective warp in about 400
lines of Kotlin instead, which kept the APK free of a native library and its ABI splits. Do the
same unless something genuinely needs more.

### The shutter

**The person takes the photograph. Nothing else does.** A round white ring where every camera app
puts it, on screen from the first frame, and pressing it calls `takePicture` and nothing else: no
flag for a frame loop to notice later, nothing read, nothing checked (user, 2026-12-05). The
screen is held on while the camera is open, because somebody handling pills is not touching the
phone. Results draw over the live preview.

**The gates are advice now, not a trigger.** Every frame still goes light, then contents, and
what it finds is on screen the whole time: "Scanning for dime", "Dime found", "More light",
"That looks right. Take the photo." None of it gates the press. Somebody looking at their own
pills and their own coin has better eyes for the frame than the segmenter does, and a frame they
chose is the frame that gets taken, blur and all.

**Automatic capture is a v2 question.** The camera used to fire by itself once the pills were in
frame, in focus and steady, with the shutter appearing only after fifteen seconds of it failing
to. Across bc013 to bc019 it did not work on a real phone over a real pill, and the time went
into the automatic path instead of into the app (user, 2026-12-07). `AutoCapture` and its tests
stay in the tree, wired to nothing, for whoever picks this up:

- **Steadiness is the part that does not work.** Comparing each frame with the one before it and
  restarting on any difference is a test a hand-held phone cannot pass: the picture never stops
  moving a little and auto-exposure keeps changing the whole frame's brightness while it settles.
  Measuring against the frame the hold started from, needing two frames over the line, a 0.2 s
  hold, and a second-and-a-half ceiling after which it fires anyway were all tried, in that
  order, and the screen still said "Hold still" for as long as anybody was willing to hold it
  (user, 2026-12-04, 2026-12-05, 2026-12-07).
- **Stillness must never silence the rest.** It ran first, which made the whole report
  conditional on it: the screen said "Hold still", the coin was never once looked for, and
  "Scanning for dime" could not appear at all however long anybody stood there.
- **"Not yet" had two meanings**, not steady and already photographed, and one answer for both,
  so a blur ceiling re-fired at a scene nobody had touched while the screen was saying the photo
  retakes itself when the pills change. They are `WAIT` and `SAME_AS_LAST`.
- **It has to be per step.** One shared instance reads the next medicine, photographed on the
  same table with the same coin, as the first scene again and refuses to fire.
- **Nothing about it is a setting.** There was a "Hold still for" number in Settings, 0.2 s to
  5 s, that no camera ever read.

**The chain says what it is doing, to `logcat`.** `adb logcat -s Dosed` follows a photograph
from the press to the next medicine: the bind, the press, the file and its size and how long the
save took, each examining step with its timings, the millimetres per pixel, how many pill regions
were found and how big, the cut in two, the verdict on whether one face is enough, which
medicines are still owed photographs and which one is being asked for. A photograph either
processed or it did not, and the screen afterwards looked the same either way (user, 2026-12-07).
Nothing is reported anywhere or kept: it is `logcat`, and it ends when the phone is unplugged.

**Both cameras are the same screen in this respect.** There are two, and only two: the
medication-addition camera (`ReferenceCamera`, used by the add-medicine screen and the reference
walkthrough) and the dose camera. Everything here is written once and holds for both, because
every one of these faults was found on one camera and was sitting in the other (user,
2026-12-05).

**Nothing on this screen may be a dead end.**
- The shutter is **never disabled** while a photograph is in flight. A shutter that goes grey at
  the moment it is wanted is the whole complaint.
- The press **says something back**: "Got it. Working on it." Measuring is not instant, and a
  screen that does not react to a press reads as a dead button.
- A photograph that neither saves nor fails releases the screen after ten seconds with "That
  photograph did not save. Try again.", rather than leaving the button disabled for ever. The
  reference camera looks on disk before it says so: that message was once shown over a
  photograph that was sitting there fully written, because the capture callback was queued behind
  the analyser (user, 2026-12-05).
- The capture callback comes back on the **main thread**, never on the analyser's single thread.
- The budget fallback, where analysis *is* the capture, is the one place the press waits: there
  is no photograph to be had without a frame there.
- **A whole new camera per photograph.** The CameraX binding is built in an `AndroidView`
  factory, which runs once, while everything round it was keyed per step: from the second
  photograph of a walkthrough on, the binding wrote to the first step's state and the screen
  read the new one, where the shutter was null. One photograph per walkthrough, every time,
  across three builds (user, 2026-12-05). `key(target)` is the fix.

---

## 6. The caregiver

There is no second app, no account and no server, and nothing about the caregiver path touches
the network. The caregiver is a phone number. (The check may consult a cloud model on a failed
dose, section 5; that is a separate path and it never carries a caregiver's details.)

### When a message goes out

**Only when a dose has an unresolved problem.** A dose that passes its check sends nothing.

| Event | Message | Image |
| --- | --- | --- |
| Dose cleared by hand (override) | "Alex: 9:00 PM dose cleared without a passing check", then what the check said: "Metformin missing.", or "Unidentified item." | Yes |
| Dose cleared by hand, no capture possible | "Alex: 9:00 PM dose cleared, no photo, camera unavailable." | No |
| Dose missed at the cutoff | "Alex: 9:00 AM dose missed." then the week behind it: "In the past week Alex took all meds on time." or "Alex missed 5 doses and took 5 on time over the past week." | No |
| Still not taken and still away | "Alex: 9:00 AM dose not taken, 8 hours, still out." | No |
| A medicine needs reordering | "Alex: Metformin, 18 left in the bottle." | No |
| The person taps Call or Text on a failed check | "Marita has requested assistance with 9:00 AM dosage." then what the check said: "Metformin missing." | Yes |

**The table is what the app sends, not a cap on what it may send** (user, 2026-12-05). A message
earns its place by being something a caregiver can act on.

**Every message says who it is about, in its first words.** A caregiver may be looking after more
than one person, and "9:00 AM dose missed" tells them a dose was missed without telling them whose.
So the name leads the body of every message, and where the channel carries a subject it reads
**"DOSED: Alex"** (MMS has a subject field; a plain text has none, which is why the name cannot live
only there). A message is read on a lock screen among other notifications, so the name has to be in
the part that shows without opening anything.

**Setup asks for that name, on the caregiver step** (user, 2026-12-05). It was dropped as one more
field to answer before the app had done anything (user, 2026-12-04), and what that left in
somebody else's inbox was "Your person: 9:00 AM dose missed", which is a text nobody can act on.
It is asked on that step because that step is what decides whether any text is ever sent: skip the
caregiver and the name is never wanted. "Next" waits for it, the field says what it is for ("Every
text leads with this: 'Marita: 9:00 AM dose missed'"), and it is editable afterwards in Settings.
**"Your person" survives only as a fallback** for a caregiver saved before that field existed; it
is not the ordinary case any more. The name goes to the caregiver's phone and nowhere else: the
second opinion (section 5) sends the photo, the expectation and the verdict, and no name, and
nothing about any of this reaches a network otherwise.

### The week behind the missed dose

**The missed-dose text carries the past week** (user, 2026-12-05). "9:00 AM dose missed" is true
and nearly useless on its own: somebody reading it in another house cannot tell a bad morning from
a bad month, and that is the only thing that decides whether they pick up the phone. So the tally
follows the alert, never leads it, and the alert is still the first thing read.

| The week | What it says |
| --- | --- |
| Nothing missed, nothing late | "In the past week Marita took all meds on time." |
| Some of each | "Marita missed 5 doses and took 5 on time over the past week." |
| One missed | "Marita missed 1 dose and took 20 on time over the past week." |
| None on time | "Marita missed 3 doses and took none on time over the past week." Never "took 0 on time". |
| A dose recorded late | Its own clause: "Marita missed 1 dose, took 1 late, and took 18 on time over the past week." A dose corrected from History is neither missed nor on time, and rolling it into either would be a false statement in the one message that has to be true. |
| An empty log | Nothing. A first-week user who misses a dose is not told they took none out of none. |

Seven days back from the dose being reported, counted off the dose log, by what each dose was
**scheduled** for rather than when it was closed: a dose belongs to the day it was due, not the
day somebody got round to correcting the log for it. The dose being reported is in the count,
because it is already closed as missed by the time the text is built, and a tally that left it out
would disagree with the sentence in front of it. The wording lives in `WeekInReview`, pure Kotlin,
so it is tested rather than discovered in somebody's inbox (`WeekInReviewTest`).

Only this message carries it. The override texts are about one dose and go out with a photograph,
the away text is about a dose that is still open, and the reorder text is about a bottle.

### The help request

**The person can ask, with the photograph of what is in their hand** (user, 2026-11-30). Showing is
easier than saying when somebody is confused about which pill is which, so the failed-check screen
offers Call and Send photo from the first dosage error rather than after three.

The words are the catalogue's, not improvised at the point of sending: **"Marita has requested
assistance with 9:00 AM dosage."**, then what the check said, then the photograph (user,
2026-12-05). It names the dose so the answer can be specific rather than "which one?", and it
leads with the name like everything else, because it is read on a lock screen beside everything
else.

**The tap is the whole of it.** Messages go with as little input as the app can get away with
(user, 2026-12-05), and that goes double here: somebody who has failed a dose check and reached
for help is the last person who should then be handed a share sheet to fill in. So **both buttons
send**, Call and Text alike, with nothing further to confirm. The choice on offer is how they would
rather be answered, not whether anything is sent, and calling sends it too so that the caregiver
who picks up is looking at the pills rather than being described them down the phone. It is sent
once per dose, so Call and then Text is one message and not two.

It goes through the outbox, like every other alert: it was handed to the phone's own messaging app
once, so the person could see what was leaving, and an unsent draft is indistinguishable from a
message that went.

**The caregiver gets the problem, not the correction.** The sentence that tells the person at the
camera what to change ("Please check your dosage and try again.") belongs to them and stops there: sending a correction to
someone in another house is an instruction to a person who cannot act on it. That holds for the
help request too, which carries the problem and not the fix.

### The photograph goes by itself

**A manual review sends the photograph with no further input.** It is the one dose where the
picture matters most, because the check did not agree and somebody else may want to look, so it
cannot depend on the person remembering to send it.

Android has exactly one way to do that without a tap: `SmsManager.sendMultimediaMessage`, which
takes an already-encoded MMS PDU and does the carrier transport itself. Nothing in the SDK builds
that PDU, so the app does, in pure Kotlin that is unit-tested byte by byte. The photograph is
shrunk to fit what carriers accept, and the copy kept in the log is untouched.

What cannot be tested off the phone is whether a carrier's MMSC accepts it. So the failure path is
explicit: **if the picture message is refused, the words go out as a plain text instead** and the
row records that the picture could not go. The alert is the words, and the words must arrive; the
attachment is the part that is allowed to fail, and it never fails silently.

The reorder message is in because ordering a refill is exactly the kind of correction the
caregiver exists to make. It is configurable per caregiver and on by default.

The away message exists because a dose held by "When I get home" can legitimately stay open for hours,
and at some point "still out" is worth knowing before it becomes "missed". It is **suppressed when
the dose would close within one re-alarm of it**, since the missed message is already coming and
two messages minutes apart about one dose is the noise this app spent a redesign removing. In
practice that means it fires for a once-daily medicine, where the window is twenty hours, and not
for a twice-daily one, where eight hours after the dose is the cutoff itself.

**Removed from the current build:** the late-dose text at T+delay, the taken-late follow-up, the
partial-dose text and the two-wrong-photos text. A dose that is merely late is not yet a problem,
and the previous build sent four messages where one was wanted.

### One caregiver, by text

For now there is one caregiver, reached by text. **There is no companion app, and there never will
be one.**

**The word is "caregiver", everywhere.** The documents this replaces called the same person a
watcher, an SMS list and a recipient, and that drift is a small example of what went wrong with
them. One role, one word, in the UI and in the code.

A caregiver is three fields, **configured in the setup wizard** (section 14, step 6) and editable
afterwards in Settings. The fourth field on that step is not the caregiver's: it is the name the
messages are about, above, and "Next" waits for it the way it waits for the number.

| Field | Required | Why |
| --- | --- | --- |
| **Name** | Yes | Not decoration. It is what the Call button on a failed check is labelled with, so someone stuck at the camera reads a person's name rather than the word "caregiver". |
| **Your own name** | Yes | Not the caregiver's. In its own card, headed "You", above a card headed "Your caregiver": both are "a name" in a flat column of fields, and that column read as though it were asking twice about the same person, which is why the field was pulled out of the step altogether once (user, 2026-12-04, 2026-12-05). Settings splits them the same way. |
| **Mobile number** | Yes | The channel that gets built. |
| **Email** | No | The fallback for the photo. A text cannot be relied on to carry an image on every carrier, and an address saved here means that failure needs no second trip through setup. |

The data model carries a **list** of caregivers, because this may get distributed later and a second
caregiver should not be a schema migration. Setup asks for one and shows no list.

| Channel | Carries the image | Status |
| --- | --- | --- |
| **Text** | Yes, as MMS | What gets built. |
| **Email** | Yes, attached | Specified, not built. It is the fallback if the MMS spike fails, and the answer if this is ever handed to someone who wants it. |

Email, if it is ever built: Jakarta Mail (`com.sun.mail:android-mail`, `android-activation`) over
SMTP, a sending account stored with `EncryptedSharedPreferences`, and `INTERNET`. A send returns a
definite result, so a failure is knowable, which is the one thing it does better than a text.

### The MMS risk

- `SmsManager.sendMultimediaMessage(context, contentUri, null, null, sentIntent)` is public API
  (API 21 and up) and does **not** require the app to be the default SMS app. It does require
  `SEND_SMS`.
- The SDK gives no public way to build the MMS PDU that call needs. `com.google.android.mms` is a
  hidden API. A PDU encoder has to be vendored (the AOSP-derived `android-smsmms` work is Apache
  2.0) or written.
- Whether it then delivers depends on the carrier's MMSC configuration.

**Spike it before building anything else in this section:** one button, one hardcoded caregiver number,
one JPEG, on this SIM and this carrier. If it works, texts carry the image and this section is done
as written. If it does not, texts carry the words and email gets built after all. Either way the
spike is throwaway code, and it is the one thing here worth finding out first.

### The outbox stays

Texts queue in Room and retry with exponential backoff. A late alert that silently failed to send
is the worst failure this app can have, because silence is indistinguishable from a dose taken on
time. If an alert cannot be sent at all, the app says so on Today.

---

## 7. Medicines and prescription import

Import is the front door, not one option of three. Setup opens the file picker immediately.
Photographing a bottle and typing one in appear only if the picker is backed out of.

This part works and is verified against a real MyChart export (six medicines, correct strengths,
correct split dose). Do not rewrite `domain/PrescriptionParser.kt`.

### Only the medication list is parsed

**The parser reads the document's medication list section and nothing else.** A clinical export
also carries allergies, lab panels, visit notes and discharge instructions, and a parser that
sweeps a whole document for a name next to a strength will invent medicines out of all of them.
Locate the medication list, parse inside it, ignore the rest. If the list cannot be located, say so
and fall back to the bottle photo rather than guessing.

Inside that section each entry keeps its own fields: directions verbatim, prescriber, written date,
day supply, refills and valid-until. Those are part of the medication list, and they are what lets
a finished course stop reminding (section 8).

- **Everything found is imported.** A name and a strength out of context are not something anyone
  can usefully judge, so there is no approval pass. Corrections happen afterwards on the dose
  times.
- **Expired prescriptions are left out entirely**, not imported and switched off. The parser reads
  the export's own dating lines (expiry, prescribed date, day supply, refills-before, and a
  course stated in the directions) and drops anything whose stated expiry has passed, silently:
  an expired prescription is not a medicine, so it is skipped the way a blank line is.
- **Supplements and over the counter items are asked for** alongside prescriptions. They are in
  the same handful, so leaving them out makes the pill count wrong at every dose. So wherever the UI
  offers to add one it reads **"Add Medication or Supplement"**: either word alone excludes the
  vitamins and supplements this app has to count, and a list that quietly excludes them gets the
  handful wrong.
- **A bottle label is a way in**, read on device with ML Kit text recognition, through the same
  parser. A label is laid out by whatever fits on a curved bottle rather than by a computer, so
  the parser handles two layouts a pharmacy export never produces, both found by photographing
  real bottles and both of which failed quietly (user, 2026-12-04):
  - **The sig printed above the drug name.** Looking only downwards found no frequency, so it
    imported as as-needed, which is a dosing error rather than a cosmetic one. Directions are now
    looked for above a name as well as below it, two lines up, stopping at the medicine above.
    One sig belongs to one medicine: a line already read as one medicine's directions is never
    read as another's.
  - **The name wrapped onto the line above its strength.** A strength is what marks a line as a
    medicine at all, so both halves were skipped and the medicine vanished. A name line followed
    by a line that is nothing but a strength is now joined into one, bracketed equivalent doses
    included: "50 mcg (2000 IU)".
- **A supplement tub carries a name and nothing else.** No strength, no directions, so there is
  nothing for the parser to recognise. The screen puts **the largest line of type on the label**
  in as the name, because the largest type on a tub is almost always the product name, and leaves
  it in a field to correct. That fallback lives with the text recognition and not in the parser,
  because it needs the height of the text, which a string does not carry. **Nothing is said about
  what was not read.** It used to warn that only the name had been read, which is a sentence about
  two empty fields that are on the screen directly below it (user, 2026-12-04). If there is no
  readable text at all, that *is* said, because then nothing happened at all.
- **Thousands separators and percentages are dosing facts.** `1,000 mg` is a thousand milligrams.
  A `2 %` solution has a strength.
- **The prescriber and the directions are kept**, verbatim, not parsed and discarded.
- **Import is reachable from the menu** after the first import, not pinned to the main flow.

### There is no import review screen

**An import lands on the dose times, grouped by time.** Pick the file and the next thing on screen
is the day: each dose time with the medicines in it and how many of each, and an unscheduled group
holding everything taken as needed (user, 2026-12-02).

**One Add Medication or Supplement button, and the dialog asks when it is taken.** The button
used to open the dialog on the FIRST dose time, so a supplement meant for 8 PM was filed at 8 AM
and the 8 PM row looked as though nothing had happened. Nothing was dropped and no screen was
stale: the preselected answer was simply wrong, and saving it took one tap. Putting a button
inside every dose time fixed that by carrying the answer, and then there were five buttons doing
one job, so there is one again (user, 2026-12-04).

- **Nothing is answered in advance.** No dose time is selected when the dialog opens.
- **One or more dose times, not one.** The same medicine at every dose time of the day is
  ordinary, so the chips are multi-select and it is scheduled into each one ticked (user,
  2026-12-04). The count applies to each, and is edited per dose time afterwards.
- **At least one dose time is required**, and there is no as-needed answer in this dialog. Add
  stays disabled until a dose time is ticked. A medicine with no dose time is not reminded about,
  not checked and not counted, so the app does not track one (user, 2026-12-04). No dose time
  used to mean as needed, so forgetting to pick filed the medicine where nothing would ever
  remind about it, and said nothing.
  - **The UNSCHEDULED group stays** (user, 2026-12-04). The dialog can no longer put anything
    there, but two things still can: an import, where a prescription is written as needed rather
    than at a time, and dragging a medicine out of every dose time. Removing the group would
    mean an imported prescription silently disappearing, so it remains as the place those land
    and as the thing you drag out of to schedule them. Nothing in it is reminded about, checked
    or counted, which is what the group says on it.

**Inside a dose time, medicines are in the order they were added**, oldest first. They were
sorted by name, so anything new landed alphabetically, which usually put it above medicines that
had been in that dose time for weeks (user, 2026-12-04).

**The button that leaves this screen says "Continue"**, not "These are the dose times".

A line-by-line review screen sat in between, every row shown against the line it was read from.
It is gone. It asked for the same corrections the dose times ask for, one screen earlier and with
no times on it, so the day was rearranged twice. Everything it offered has a home that is at
least as good:

| What the review screen did | Where it happens now |
| --- | --- |
| Correct a misread name or strength | The medicine's own screen, opened from the medicines list |
| Delete something that is not a medicine | The same screen, "Remove this medicine" |
| Put a medicine in a different dose | Drag it, on the dose times |
| Take one out of every dose | Drag it to unscheduled, on the dose times |
| Type one in with no file to read | The one-medicine screen, from "Type one in" |

**Importing twice does not import twice.** With nothing in front of the database, a second run of
the same export would put every medicine in again, and two of one medicine in one dose is a dosing
error that nothing on screen would call one. A medicine whose name and strength are already there
is skipped.

**Mind the status bar inset.** The old build clipped a screen's title ("6 medications found" cut
off at the top) for want of one, and it was almost certainly not the only screen affected. Apply
insets everywhere rather than discovering them one screen at a time.

### A medicine opens as something to read, not a form

Name, strength on its own line, which doses it is in and how many pills, reference thumbnails that
expand to full size, and the full prescription folded away: prescribing doctor, directions
verbatim, written date, day supply, refills, valid until, and the imported line character for
character.

---

### The menu

Today has a menu of direct links. It replaces the two rows of one-word buttons ("Doses / Meds / Box
/ History / Places") that had to be guessed at.

- **It opens from a hamburger at the top right of Today** and is a screen of its own, not a panel
  over the day. The right is where a thumb is, and a drawer over Today would put the dose behind a
  scrim, which is the one thing the screen is for.
- **One group per thing a person thinks in**, and each group's own screen sits behind the first row
  of it: **Medicines & supplements** (prescriptions, then the list, every row opening that medicine),
  **Dose Times** (the times and what is in each), and **Pill box** (the week). Every medicine as its
  own menu entry was an earlier design and is dropped: it put six rows of one kind of thing above
  every other destination, and the menu stopped reading as a menu.
- **Everything else** is a fourth group at the foot, where it does not compete with those three:
  reference photos, history and export, home, settings and setup.
- **Call <caregiver>** (section 5) is pinned under them, labelled with a person's name and never
  with the word caregiver.
- It is a menu of destinations, not a menu of choices, which is why it does not break principle 4.

### The pill box week

The third group is the week as the box itself: **a column per day, a row per dose time**.

- **No compartment is ever empty.** An empty square says nothing, and a square with a mark in it
  says which state the dose is in. A dose still to come is the Dosed tick in grey, not a blank.
- Seven states, each with its own mark and all of them named on the screen: Dosed, Dosed late,
  Dose Now, Waiting for home, Manual review, Missed, To come. A day before anything was ever
  logged is To come rather than Missed: the app was not watching yet.
- **Refill now sets the box back to a full week**, counted from the schedule rather than guessed
  at. Filling moves pills from the bottle into the box and consumes nothing, which is what makes a
  reorder visible while a full box still stands between somebody and running out (section 12).

---

## 8. The schedule

- **All dose times on one screen.** Drag a medicine between times to reschedule.
- **Separate blocks per time.** A combined "9 AM / 9 PM" list is wrong.
- **No checkboxes.** A medicine is either in a time block or in Unscheduled.
- **Add a dose time from that screen**, as many as needed.
- **Splitting the day is a switch, on by default**: two doses, twelve hours apart. While it is on
  the times are not editable and each block says so, which is what keeps the simple case to one
  decision. Turn it off and every time is set by hand; the case to hold is 9 AM and 8 PM, which no
  even split produces. What the twelve hours are measured from is open (section 20), because
  section 3 has no first dose to anchor to.
- **A time that crowds its neighbour is warned about and then allowed.** The warning states the
  consequence worked out from section 3 rather than objecting in the abstract: "That is 40 minutes
  after the 9:00 AM dose. The 9:00 AM dose would get a 30 minute window and would close exactly as
  9:40 AM opens." Then **Use 9:40 AM**, or pick another. The person may always confirm, because a
  schedule the app refuses to accept is a schedule that gets kept on paper instead. The gap that
  trips the warning is open (section 20).
- **No stated frequency means as needed, and as needed is never scheduled.** It appears,
  unscheduled, and is not reminded about. It can still be logged.
- **Different amounts at different times is normal.** A total daily milligram dose that needs
  several pill sizes is carried as "1 then 2", never averaged. Halving an evening dose is a dosing
  error, not a rounding one.
- **No dose time is special, and there is no limit on how many there are.** A prescription may
  call for two a day or six; the schedule screen takes as many as it needs. Nothing anchors to a
  first dose.
- **Import proposes the times from the directions**, and every one is editable. Times are stated
  outright ("9 AM and 9 PM"), never "spread evenly".

### What is in a dose

Opening a dose time lists its contents in two groups, in this order:

1. **Needs an image.** Pills and anything else identifiable. Measured liquids belong here.
2. **No image.** Inhalers, injections, anything with nothing to show.

- A medicine of **unknown form lands in the top group**, because asking for the photo is the safer
  default.
- **Drag a medicine between the groups** to change it, the same gesture as dragging between dose
  times. No switch, no trip to Settings.
- The grouping is **per medicine, not per dose time**. A physical form does not change by time of
  day, so a medicine moved once stays moved everywhere.

### Prescriptions that run out

**Only a stated expiry may stop a reminder.** Not supply arithmetic, because a chronic medicine
dispensed 30 days at a time and quietly renewed looks identical to a finished course, and
switching off a live reminder is a missed dose. And **not a refill-by date**: "3 refills before
December 1, 2026" is the date the pharmacy stops filling it without a new authorisation, not a
date the medicine stops being taken. An export carries that line under every medicine printed
below it, so reading it as an end date stopped a whole medication list on one morning.

A lapsed course is announced on Today with a one-tap **It has been renewed** that re-arms its
alarms immediately.

### A course of a stated number of days

**Most medicines do not end. The ones that do say so in the directions**, in words: "for 10
days". That is the only thing that gives a medicine a course. A day supply is how much was
dispensed, never how long to take it for.

- **Day one is the day the first dose is actually taken**, not the written date, which on a real
  export can be a year old. A course that has not been started has no end.
- The course ends at the **last dose of its final day**, and that dose's success screen says so:
  "amoxicillin: that was the last dose of the 10 day course." Said at the last dose of the day
  rather than the first, because an earlier dose of that day is not the last one.
- **That is the whole announcement.** No notification afterwards, no banner on Today, no message
  to the caregiver. From the next day it is simply not part of the dose.

### Refills that lapse soon

The refill-by date ends nothing, so the only useful thing to do with it is say so **in advance**,
while there is still time to get the repeat written: a notice on Today from 14 days out, counting
down, as part of the ordinary day.

- **Nothing is ever said once the date has passed.** A date two months gone is noise on a screen
  whose job is the next dose.
- **Never during an import.** An import is a page of medicines being checked against a
  prescription; a pharmacy errand in the middle of it is an interruption, not news.
- A medicine whose course has finished gets no refill notice: it said its piece at its last dose.

### An evenly split day

Moving a dose time by hand leaves the day lopsided, so the app **offers** the even day: the
earliest time stays, the rest move to meet it, two doses 12 hours apart, three 8, four 6. One
prompt with the times spelled out and one button. It is never applied silently, because moving a
time was deliberate and the other times belong to the person too.

---

## 9. Reference photos

**The app speaks as I, not as DOSED and never as it** (user, 2026-12-04). "I need a reference
image of each pill", "I can't use the camera", "I can't recognize your size reference". The name
is still capitalised wherever it is the name, and it is still what the person did: "You DOSED".

Required. The check needs them, so they are not optional and not skippable for a medicine that is
in a dose.

- **It opens on what it is for.** The camera compares what is in your hand against these
  photographs at every dose, and the bottles want fetching before it starts, so the first screen
  says both and lists the medicines to go and get. Being asked for a photograph, or for the
  camera, with nothing on screen to say why is what this replaces (user, 2026-12-03).
- **The user is walked through taking them**, one medicine at a time, with a success step and
  automatic advance to the next. Not a list to keep revisiting.
- **Instructions are specific and change by form.** Liquids, inhalers, creams and anything else
  get their own wording. Not every medicine is a pill.
- **The gather screen tells; the next screen asks** (user, 2026-12-05). The walkthrough keeps the
  shape it had, and the question is added to it rather than put in front of it. The buttons say
  where they go and nothing else: **Next** on the gather screen, since the sentence above it
  already says what to fetch, and **Continue and Open Camera** on the screen that asks, since that
  tap both keeps the answer and opens the camera.
  - The **gather screen** lists the bottles to fetch with the card or coin among them ("For size
    reference only, a magnetic stripe card (or similar) or a US quarter, dime, nickel or penny"),
    says what happens to a card ("Any card will do, even an expired one. I measure its long edge
    and nothing else: no number is read, nothing is stored, and it is never charged"), and has the
    button, now reading "Next".
  - The **next screen**, the one that opens the camera for a medicine, asks "What are you using
    for size reference?" over five options: Magnetic Stripe Card (or similar), Quarter, Dime,
    Nickel, Penny. "Continue and Open Camera" is dead until one is picked. The answer is carried to
    the next medicine rather than asked again, and is still shown there so it can be changed
    halfway through a walkthrough.
  - The same question, as one tap that opens the camera, is on the retake row of a medicine's own
    screen (user, 2026-12-04).
- **Two pills, one each way up, in one photograph.** "Put 2 pills down with your card, one face up
  and one face down", with "Or if you prefer, use 1 pill and I'll prompt for a 2nd image" under
  it, quieter and on the same screen: a suggestion that reads as a rule leaves somebody with one
  pill left in the bottle stuck (user, 2026-12-04). Not offered for a half tablet, which is flat
  on one side, so two of them lying down are not two faces. Both sides are then on record from one shutter press
  instead of two rounds with the pill turned over in between. There is one file per face and one
  region described per file, so the photograph is cut in two: the left pill becomes the front, the
  right one the back, each cut with three quarters of its own size round it so the surface is
  still most of the cutting and the segmenter can still find the background. The card is cut away
  with the rest, which costs nothing, because the pill was measured against it as the shutter went
  and the millimetres are already on the row. One pill in the frame is not an error: the
  walkthrough asks for the second side the way it always did.
- **The ruler is named in the instructions.** "Put 2 pills down with your dime": they named it
  on the way in, so it is the thing in their hand rather than a category. While the camera is
  still looking for it, it is "size reference" instead, and it takes its name only once it has
  been matched (section 9, the hint).
- **No instruction says what surface to use.** It said "on a dark surface", which is the app
  asking the person to arrange the world for the segmenter's convenience, and which was also
  wrong: the first frames it ever saw were on dark leather, and the dark was never the problem.
  Finding the pill is the app's job (section 5).
- **The camera is the app's own, not the phone's.** `ACTION_IMAGE_CAPTURE` handed the job to
  whatever camera app was installed, and with it the shutter, the focus and the flash. All three
  were wrong here: its shutter did more than take a photograph,
  and the flash fired every time and washed a yellow pill out to white (user, 2026-12-04).
  - **Neither camera ever flashes, and both have a torch.** At close range the LED is a point
    source hard against the subject: it blows the highlights, the phone's own body shadows the
    pill from the other side, and colour carries 0.28 of the match weight, so a pill recorded as
    white poisons every dose checked against it afterwards. A **flash** makes that worse in a
    particular way: it fires at the capture and not in the preview, so the gate judges one scene
    and the file records another. A **torch** is on continuously, so the preview, the gate and
    the photograph are all lit the same way, and it can be turned off again when the picture
    looks washed out.
    - The control is the chip in the corner, reading **LIGHT**, off by default. It was a chip
      reading NO FLASH, drawn exactly where a camera app puts its flash toggle and not tappable
      (user, 2026-12-04).
    - **The dose camera had `FLASH_MODE_AUTO`** until now, so a reference taken in room light
      could be matched against a dose lit by the LED. Both are off, and both have the same
      torch.
  - **It does not want a close-up.** The segmenter discards any region covering more than a
    quarter of the frame, so a pill filling the screen is thrown away as background. About a
    hand's width across the frame, with the pill and the card both in it, puts a 10 mm pill at
    roughly 128 px at 1080p and more on full sensor resolution, which is ample.
  - **Nothing is examined before the shutter.** No `ImageAnalysis` use case is bound on either
    camera: preview and capture, and that is all. Every frame used to be segmented, the ruler
    looked for and the pills counted, to decide whether the frame was worth taking, which is the
    same work the photograph gets anyway. Thirty times a second it ran the phone hot and
    allocated about 200 MB a second to answer a question the person answers by looking at their
    own table (user, 2026-12-07). The live screen says one static line, "Fit the pills and your
    dime in the frame", and carries the shutter.
  - **The report comes after the shutter, over the ghosted camera.** The preview stays where it
    is, dimmed, and the search goes by as a list, each line settling into what became of it:

    | | |
    | --- | --- |
    | **Scanning for quarter** | then **Quarter found**, or **I can't recognize your size reference** |
    | **Scanning for folic acid 1 mg** | then **folic acid 1 mg found, both sides** or **, 1 side** |
    | **Saving both sides of folic acid 1 mg** | then **Both sides of folic acid 1 mg saved** |
    | | then **folic acid 1 mg ready**, and the next medicine comes up |

    This is the one moment that knowledge is worth anything, because the answer to a photograph
    that cannot be used is to retake it there and then, with the pills still on the table (user,
    2026-12-07). A spinner followed by a failure, or by nothing at all, is what it replaced: the
    walkthrough was seen to come back to the medicine it had just photographed with no idea
    whether the photograph had been read, stored or thrown away.
    - **The medicine is named in the report**, not called "medication", for the same reason the
      instruction names it.
    - **Which face is the front is nobody's business.** Two pills down means both sides are on
      record, whichever way round they went (user, 2026-12-04), so the line counts sides rather
      than naming them.
    - **A failed line ends in one way out, and it is to take it again.** "Take it again"
      returns to the live camera with the preview never unbound. There is no "use it anyway":
      a photograph the app could not read is not a reference, and one kept anyway is a medicine
      that cannot be size checked for as long as it is taken (user, 2026-12-07).
    - **No ruler in the photograph is a failure, not a note.** It was stored quietly, with the
      size left null, and the first anybody knew was the medicine's own screen saying the size
      was not there: on a real phone both faces of a medicine went on record with no size at all
      and the walkthrough moved on (user, 2026-12-07). Size is the whole of what separates two
      strengths of one tablet, which are the same colour, the same shape and the same markings,
      and both of those were in the same person's doses. Insisting costs seconds, once, at
      setup.
    - **A stored face with no size does not count as a reference.** Both the walkthrough's queue
      and the "has this dose been photographed" check ignore it, so rows left by an older build
      are asked for again instead of failing the size check of every dose from now on.
    - **The ruler can be changed right there, and the same photograph read again.** Under a
      missing-ruler failure sit the same buttons as the screen before the camera, asking what is
      actually in the photo. Picking one re-reads the photograph on disk against it: no retake,
      because it may be the right photograph of a coin the app was never told about. The choice
      carries to the next medicine, since whatever is on the table stays on the table. The app
      was looking for a dime while a nickel was lying there, and the only way out was backing
      out of the camera (user, 2026-12-07).
    - **Naming the wrong coin is worse than naming none.** Nothing in a photograph says which
      coin is in it: that is the problem a ruler exists to solve, so `CoinScale` finds a disc and
      measures it as whatever coin it was told about. A nickel called a dime is a disc found and
      a scale 16% out, and every pill measured against it is recorded 16% small, silently. Size,
      shape and colour are the three things a match is made on, so a wrong size is not a missing
      check but a wrong one. Hence the question is asked in the person's hand's own terms, twice:
      on the way to the camera, and again the moment the ruler is not found.
    - **It is still the contents, never a match.** Whether the pills are the right pills is the
      check's question, at dose time, and a reference walkthrough that refused a photograph for
      not matching would be refusing the thing it is there to learn.
  - **The ruler is named because they named it.** "Scanning for quarter" rather than "scanning
    for size reference": a coin's denomination cannot be read off a photograph at this size, so
    the app knows which coin only because it was said on the screen before the camera, and when
    it cannot find that coin the useful thing to say is that it cannot recognise it and another
    card or coin will work (user, 2026-12-04).
  - The largest still the camera offers, quality over latency. This one photograph is matched
    against for as long as the medicine lasts and nothing is waiting on it.
- **A card goes in the frame, as a ruler, and the camera waits for it.** A credit, bank, loyalty
  or library card: they are all 85.60 mm by 53.98 mm. It is what records the pill's size in
  millimetres, which is what lets a 10 mg be told from a 20 mg (section 5). Flat and square to
  the frame. Nothing on the card is read, kept or sent, and the screen says so.
  - **It is in the list of things to fetch**, in the same type as the medicines, reading
    "A bank or credit card (for size reference only)", and the button under that list says
    "I have my medications and a card". It was two paragraphs below the list, where a few
    medicines pushed it off the bottom of a screen that then asked only about the medicines, and
    those paragraphs explained the ruler and the privacy at a length nobody needed: what it is
    for fits in the brackets, and where to put it belongs on the capture screen (user,
    2026-12-04).
  - **It is in the instruction on the capture screen itself**: "Place 1 pill on a dark surface,
    with your card beside it", and every other form's wording likewise. The intro screen is not
    where somebody is standing when they need to know (user, 2026-12-04).
- **A medicine can have more than one shape**, added from the medicine's own screen rather than
  in the walkthrough, which only ever asks for the first. Any shape matching passes (section 5).
- **One photograph, and the app decides whether it needs another.** A pill at dose time lands
  whichever way up it falls and nobody is going to turn pills over to help the camera, so the
  question is whether the stored face covers both. A **plain** face does: the other side looks
  much the same. A **marked** one does not, so an imprint, a score line or printed text means the
  other side is asked for, and the screen says which of the two reasons it is. The second reason
  is **another medicine in the same dose that looks like it**, where the other side is the thing
  most likely to separate them. Where the measurement cannot tell, it asks: a photograph costs
  one tap now, a pill that will not match costs a failed dose every day until somebody works out
  why (user, 2026-12-03).
- **The threshold is not validated.** It is set so a plain tablet passes and a scored one does
  not, tested against synthetic pills, and it wants a corpus of real photographs before anybody
  trusts the number.
- **The screen that opens the walkthrough says what it is for, not how it works.** One line:
  "DOSED needs a reference image of each pill, so it can verify you have DOSED correctly." It
  opened with what happens at every dose and how the comparison is made, which is the app's own
  business (user, 2026-12-04).
- **No counts anywhere.** Never "1 of 10". It implies a target and the number is meaningless.
- **Button copy names the job and the thing it acts on.** "Take Reference Images", "Enter
  Manually", "Select Prescriptions File", "Photograph the bottle". Never "take an image", never
  "needs image", and never a bare "Take the photo", which names no object (user, 2026-12-04).
- **There is no "dosage cannot be verified" control.** Out of scope for this version (user,
  2026-12-04). It was the walkthrough's way of saying a medicine's dose can never be checked, and
  it turned the check off for that medicine from inside the walkthrough. A medicine that cannot
  be photographed usefully is instead dragged into the no-image group on the dose times screen,
  which is the same decision in the place that already owns it. Worth knowing: a dose containing
  a medicine with no reference photograph does not sound (section 3), so that drag is what makes
  it sound again.
- **Retaking replaces.** A refill that looks different is the reason to retake, so the old photos
  are wrong rather than extra.
- **The pill count question is optional** and reads "Skip for now", not "I don't know". A skipped
  count must never trigger a refill alarm, because count 0 is not out of stock.

Reference capture is the one place a surface is prescribed, because it is a single controlled shot
taken once. The dose screen never prescribes one (section 5).

---

## 10. Home and away

Kept, and it costs far less than it used to.

**There is no geofence.** There was, and it was the single most expensive thing in the app: a
geofence monitors continuously so it can report a boundary crossing at any instant, which means
Play Services sampling GPS and scanning Wi-Fi around the clock, worse while moving, worse again
during the 2 minute dwell needed to ignore a drive-by. All of that to answer a question that
matters for about half an hour a day.

**The app only cares where the phone is at two moments**, so it only looks at two moments.

| When | What it does |
| --- | --- |
| The alarm fires | Read which Wi-Fi network the phone is on. On the home network, the alarm behaves normally and "When I get home" is not offered. Not on it, and it is. |
| While a dose is held for home | A network callback fires the moment the phone joins a network, which is the fast path and costs nothing because the radio is already on. A **15 minute timed check** is the backstop for a callback that was missed or never registered. |

Both are a read of the connection the phone already has. No scan, no location fix, no coordinate.

- **Home is matched by a fingerprint of the connection**, not by the network's name: the
  gateway, the DHCP server, the DNS servers and the search domain, which are what the connection
  exposes to any app. The name and the router's address are location data as far as Android is
  concerned, and reading them cost `ACCESS_FINE_LOCATION` and `ACCESS_BACKGROUND_LOCATION`, for a
  medication reminder. **Those permissions are gone and the app has none.** The trade is stated
  rather than discovered: a BSSID is unique to one router and a fingerprint is not, so two
  networks with identical gateway, DHCP server and DNS would match each other. Matching one means
  being joined to it, which means having its password.
- **No coordinates are read or stored.** Latitude, longitude and the radius existed only to draw a
  circle for the geofence to watch. Keeping someone's address for no purpose would be worse than
  pointless. The home screen says as much in those terms: "Dosed reads which Wi-Fi network the
  phone is on, and uses that alone to tell when you are home. No location data is read or kept."
- **Home can be changed by hand at any time.** The home screen asks which network you are on at
  home, and offers it by name: **In range now** with the one the phone is on at the top, **Used
  before** for somewhere you go back to, and **Add a network by name** for a hidden one, which
  never appears in a scan and so has to be typed. There is one home at a time, so a new one
  replaces the old and the screen says which. Today carries the same offer as a row, because away
  from home is exactly when it is wanted and the menu is two taps further off.
- **The question is "are you home now", not "which network is home".** The app cannot list
  networks by name without the location permissions it no longer has, so it does not pretend to:
  the person taps one button while standing in the house, and the connection they are on becomes
  home. Travelling is the same gesture, which is why there is no trip state and no expiry.
  Nothing on the screen says "BSSID", "SSID", "gateway" or "access point".
- **That is not travel mode coming back.** No distance trigger, no calendar, no trip state, no
  expiry: one network, replaced when the person says so. The cut at the end of this section
  stands.
- **No "I'm home" confirmation.** Arrival is treated exactly like an active alarm.
- **The alarm resumes a configurable offset after rejoining the home network**, default 5 minutes.
- **A held dose is not silent until they walk in.** It sounds again every 4 hours while still
  away (configurable), because the point of holding is to stop nagging someone in a car park, not
  to let the dose slip their mind entirely. The caregiver is told at 8 hours, under the guard in
  section 6.
- **The missed cutoff still applies, unchanged.** A dose held for home closes at the same cutoff as
  any other, and there is no separate hard deadline. One concept, not two. Because the cutoff is
  measured back from the next dose, a held dose already gets as long as the schedule allows.
- **If no home is set, "When I get home" is hidden.** Take now and the delay still work.
- **Opening the app ends a hold.** Somebody holding the phone with a dose waiting is somebody who
  can take it, so the waiting stops and the alarm sounds now rather than after the arrival offset.
  **It does not close the dose.** A hold is a delay with a condition instead of a timer, so what
  ends is the waiting and nothing else; clearing is still I DOSED and putting it off again is
  still the delay (user, 2026-12-04). This replaces the **I am home** button, which was one tap
  for what opening the app already says.
- **There is no Forget.** "Make this network home instead" is on the same screen and `setHome`
  clears the stored row before it writes, so a button whose only distinct effect was to leave no
  home at all earned nothing (user, 2026-12-04). The cost is that the hold-until-home behaviour
  cannot be switched off once a home is set; if that is wanted it belongs in Settings as a
  toggle, not as a Forget button.
- **Arrival never closes anything.** It clears the waiting flag and sets the next alarm. The dose
  closes at its cutoff or when the person closes it, and at no other time.
- `HomeMonitorService` runs only while a dose is actually held for home, hosts the callback (an
  unhosted callback dies when the process is frozen), and stops itself the moment nothing is
  waiting. The timed check cancels itself the first time it finds nothing waiting.
- The home fingerprint never leaves the phone. No text ever carries anything about location.

### When Wi-Fi is off

Switching Wi-Fi off is the one failure that makes home detection impossible, and it is where the
geofence used to be the backup. So the app says so rather than waiting it out.

**It cannot fix it itself.** `setWifiEnabled` has done nothing for third-party apps since Android
10, deliberately. What it can do is say the radio is off and put the toggle one tap away, through
the system's slide-up internet panel (`Settings.Panel.ACTION_INTERNET_CONNECTIVITY`), so nobody
goes hunting through Settings and then has to find their way back.

Reading whether the radio is on needs only `ACCESS_WIFI_STATE`, which is granted on install, so
this works even when location permission is missing.

**Three states that used to be one.** "Not on Wi-Fi, or location permission is missing" served none
of them, because each has a different fix:

| State | What it says | The fix |
| --- | --- | --- |
| Off | "Wi-Fi is off." | One tap to the internet panel. |
| On, no location permission | "Android will not say which network this phone is on without location permission." | Grant the permission. |
| On, not connected | "Wi-Fi is on but not connected to anything." | Join the network. |
| Connected | The network's name. | Nothing. |

Where the app says it:

- **Setting home**, in setup and on the home screen. Wi-Fi off is shown **before** the location
  permission ask, because asking for a permission to read a radio that is switched off is the
  wrong order.
- **While a dose is held for home**, as a notification: "Wi-Fi is off. Dosed cannot tell when you
  get home, so the evening dose will not sound on arrival." Tapping it opens the internet panel,
  not the app, because the fix is a toggle rather than a screen in here. It posts under one id with
  `setOnlyAlertOnce`, so the 15 minute check can keep calling it without it sounding more than
  once, and it is cancelled when Wi-Fi comes back or the hold ends.
- **Not at the dose alarm.** Someone whose alarm is going off does not need to be told about their
  network settings. With Wi-Fi off, "When I get home" is simply not offered and the alarm behaves as an
  ordinary one, which is the right default: never offer a hold that cannot be released.

**What is still given up.** If the prompt is ignored, arrival is never detected. The consequences
stay bounded: the missed cutoff closes the dose exactly as it would any other, the manual **I'm
home** button works, and so does simply taking the dose.

### What this costs in battery

Estimated, not measured. The numbers below are for a phone with a roughly 5,000 mAh battery (about
19 Wh), two dose times a day.

| What | Per day | Why |
| --- | --- | --- |
| Exact alarms and the 6-hourly worker | under 0.05% | A dozen wakeups of a second or two. Nothing. |
| Camera and the check, per dose | 0.1% to 0.3% | About 2 W while the camera is open, for 15 to 30 seconds a dose. Retries and a few failed checks still keep this under half a percent. |
| Screen time for the interaction | 0.1% to 0.2% | Unavoidable, and smaller than reading one text message. |
| Wi-Fi network callback | about 0% | Passive. The radio is already on, and nothing scans. |
| The 15 minute home check | about 0% | Four wakeups an hour, only while a dose is held, each one a property read. |
| Foreground service while a dose waits for home | 0.1% to 0.5% per hour held | Callback-driven, not polling, and it stops itself the moment nothing is waiting. |

**Under half a percent a day.** There is no longer a line in this table that is not rounding error.

Before the geofence came out it was 2% to 4% a day, and the geofence was essentially the entire
bill. For context, half a percent is well below what a messaging app costs sitting idle, and
nothing at all next to screen-on time.

**Three things would break this**, and all of them are the kind of bug that only shows up on a
device:

1. `HomeMonitorService` failing to stop itself when nothing is held for home. A foreground service
   running all day is a different order of cost. Verify it stops.
2. The 15 minute check rescheduling itself forever after a dose closes. It is written to cancel
   itself the first time it finds nothing waiting. Verify that it does.
3. The camera being left bound when a screen is backed out of. Verify the preview releases.

The way to know the real numbers is `adb shell dumpsys batterystats --reset`, a day of normal use,
then reading `dumpsys batterystats` back. Worth doing once a build has been on the phone for a day,
because every figure above is an estimate.

**Travel mode is cut.** The auto prompt at 50 miles, the calendar reading of hotel reservations
and the trip-home expiry are all out: three permissions and a conversational state machine for a
case that degrades safely without them. Away from a known home, a dose behaves as an ordinary
alarm and the cutoff closes it. No trip-home table, no travel settings, no auto prompt. If it is
wanted later it comes back as its own piece of work.

---

## 11. The pill organizer check

Kept. It is a second occasion to catch something being done wrong, at the point where pills leave
the bottle, which is where a mistake gets made once and then repeated for a week.

Photograph the filled box. Find it as the one large non-background region, take its corners as the
extremes of x+y and x-y, flatten it with a projective transform, cut it into the configured grid
and check each compartment against its dose. If it cannot resolve enough compartments, fall back
to one photo per day.

**Filling the box consumes nothing. It moves pills from the bottle to the box**, which is exactly
what makes it the moment a reorder becomes visible: see section 12. Counts come down at the dose,
not at the fill, because that is when a pill is actually taken.

A failed compartment reports which day and what is wrong, and like a dose it can be overridden.
An overridden fill goes to the caregiver with the image.

**Nothing like this has ever run on a device.** The old build's grid reader and projective warp
were tested as pure Kotlin and never saw a real pill box. Write the new ones the same way, pure and
testable, and treat the whole feature as unproven until a real box has been read correctly and a
wrong one caught.

---

## 12. History and export

- **History** is a read only log by day: what was taken, what was late, what was cleared by hand
  and what was missed. Overrides show what the check said at the time.
- **Export** to CSV and to a black and white PDF. A doctor may find the log useful, so the export
  is a first class feature, reachable from History and from Settings.
- **The export carries no images, no delay counts, no retake counts and no location.** It carries
  the dose time, the medicines, the status, the time it closed, and for an override what the check
  said. **A test asserts the absent columns**, so a future column cannot quietly add location or
  retake counts to something a doctor sees. Keep that test and extend it; never delete it to make
  room.
- **Override photos are kept for a configurable retention, default 30 days**, then deleted. They
  are visible on the dose in History. Photos from doses that passed are discarded immediately and
  never written.

### Stock, and when to reorder

Two numbers per medicine, because a bottle and a pill box are different places:

| Number | What it is |
| --- | --- |
| **Total** | Everything on hand: bottle plus whatever is loaded in the box. |
| **Box** | How much of the total is currently out in the organizer. |
| Bottle stock | Derived: total less box. This is what a reorder is judged against. |

- **The total comes down at the dose**, on Taken and on a manual review, never on Missed.
- **Filling the box moves, it does not consume.** The total is unchanged and the box goes up, so
  bottle stock falls.
- **Reorder when bottle stock reaches the threshold**, default 20 units, overridable per medicine
  because pack sizes differ.

The worked example, which is the whole reason it is modelled this way: **30 on hand, 10 loaded into
the box, so 20 in the bottle, and a 20 threshold fires the moment the box is filled.** That is the
right moment. It is when you can see the bottle is low, with a box full of pills still ahead of you
to cover the wait for a refill. A threshold on the total would not have fired until you were nearly
out.

- **A skipped count never warns.** Zero is not the same as out of stock, and the count question in
  setup reads "Skip for now" for exactly this reason.

---

## 13. Settings

**Every number in the app is configurable.** Settings live in one screen reachable from the menu,
never in the daily path, so the no-choices principle holds where it matters. Defaults are chosen
so that the app is correct without anyone opening this screen.

| Setting | Default | Range | Notes |
| --- | --- | --- | --- |
| Alert delay / repeat | 10 min | 10 to 60 min, 5 min steps | 10 is a hard floor: Doze throttles exact alarms to about one per nine minutes |
| Dose window | 4 h either side | 1 to 12 h | Section 3. The only thing that decides whether a dose can be taken. Two dose times closer than twice this overlap, which is warned about and allowed |
| Split the day automatically | on | on/off | Two doses, twelve hours apart, with the times not set by hand. Turning it on reshapes the day and moves nothing out of a dose; a schedule that says otherwise turns it off, because an import that found three dose times has found three dose times |
| Home reminder offset | 5 min | 0 to 60 min | After rejoining the home network |
| Held dose re-alarm | 4 h | 1 to 12 h | How often a dose held by "When I get home" sounds again while still away |
| Away alert to the caregiver | 8 h | 1 to 24 h | How long a held dose goes untaken before the caregiver is told |
| Home network check | 15 min | 5 to 60 min | How often the Wi-Fi network is read while a dose waits for home |
| Second opinion timeout | 30 s | 5 to 120 s | Not a wait: the local verdict shows at once and this only bounds how long the answer may still arrive |
| Second opinion | on | on/off | Off means the local verdict is final and no photo ever leaves the phone |
| Repeated-failure threshold | 3 | 2 to 10 | The same failure this many times and the screen offers a manual clear and the call button |
| Reorder at | 20 units | 0 to 500 | Bottle stock, not total. Overridable per medicine, because pack sizes differ |
| Override photo retention | 30 days | 1 to 365 days | |
| Alarm sound | device alarm default | any alarm sound | Silent is not offered. Changing it rebuilds the notification channel under a new id, because Android ignores a sound change on an existing channel |
| Full screen alarm | on | on/off | Needs `USE_FULL_SCREEN_INTENT`, granted in system settings on a sideload |
| Caregiver | empty | one, the model holds a list | Name, mobile number, optional email. Dose problems always on, reorder warnings default on |
| Name on messages | empty | any | The person's own name. Leads the body of every caregiver message and is the MMS subject, because a caregiver may have more than one patient. Section 6 |
| Organizer grid | 7 by 1 | rows by columns | |

**There is no first-dose-time setting.** It used to anchor a proposed schedule, which made one
dose time special. Import proposes times from the directions and every one of them is editable on
the schedule screen, which is simpler and treats them as equal.

Also on the screen, not configurable: where the export folder is, and which build is installed.

**"Every number" means timing and behaviour, not the matcher.** The match, plausible-match and
lookalike thresholds in section 5 stay constants in pure Kotlin, tuned against the photo corpus and
covered by tests. They are not settings and must never become settings: a slider that quietly
loosens the check is a way to break it with no symptom, and nobody can judge the right value for a
cosine distance by feel.

**Cut from the current settings:** app lock, update manifest URL, travel distance. See section 16.

---

## 14. Setup

### How it looks

The screens were drawn before they were built, and these are the rules that came out of that.

- **The page follows the phone.** White in the light theme, near-black in the dark one. No dynamic
  colour: a wallpaper-derived palette would pull the app away from its own icon and splash, and it
  would take the contrast out of the app's hands, which it cannot afford.
- **Indigo is the one brand colour**, and it is the icon's own. The dose card is indigo with white
  on it in **both** themes, because it is the one thing on Today that has to look the same whatever
  the phone is set to.
- **The person sets the text size, on the first screen of all.** Before the permissions, before
  the medicines, before anything: a slider from 16sp to 34sp with a sample drawn at the size being
  chosen, because every screen after it is unreadable if this is wrong, including the one that
  would have offered to fix it. The floor was a fixed 14sp, then a fixed 16sp (user, 2026-12-05),
  and a fixed anything is a guess about somebody's eyes. Somebody who takes a medication every day
  is likelier than average to see badly, and the person this was built for could not use the app
  at all with their glasses broken (user, 2026-12-07). Changeable afterwards under Settings,
  "Reading the screen", and never asked again once answered.
- **That number is a floor, not a size.** Body text is exactly it, titles and headings are fixed
  multiples above it, and only notes, units and supporting lines go under, by a tenth. The ramp
  stays a ramp at every setting, so a screen keeps its shape instead of collapsing to one size. It
  is built in one place, `dosedTypography(baseSp)`, and every screen reads from there. Sizes are
  in `sp`, so the phone's own font-size setting still multiplies all of it.
- Somebody reading these screens may not see small or low-contrast text at all, and a reminder
  that cannot be read is a dose that gets guessed at. Greys are dark enough to read on white, not
  decorative.
- **Hit targets are 48dp or more.** The minus and plus either side of a number included.
- **Dose, Dosed.** A dose time is written "9:00 PM Dose" so a time of day cannot be read as a
  length, and a length is written "in 3:42" or "3:42 remaining" so it cannot be read as a clock
  time. The two never appear on a card without those words.
- **Today's card has three states in one place, at one size**: a dose that can be taken ("Dose
  Now", with "Take by 1:00 AM, 3:42 remaining" and the button), a dose that cannot be taken yet
  ("Next Dose", "9:00 PM Dose in 3:42", "Can be taken from 5:00 PM", and no button), and no dose
  times at all. **Dose Now is a state, not a control**: no fill, no border, nothing to press.
- **Every banner carries its own fix.** A revoked permission reported without a way to grant it is
  worse than no report: it tells somebody their app is broken and leaves them there. Where Android
  has stopped asking, the fix becomes the app's own page in Settings, which always works.
- **The camera is black whatever the theme says**, with no panels, no cards and no decoration. The
  photograph is the screen, and the only words on it are the ones that have to be read while
  holding pills. It says what it is set to: **AUTO** flash, because the commonest reason the check
  cannot find the pills is not enough light, and **CLOSE**, focus and exposure pinned to the middle
  of the frame, which is where a handful of pills is.
- **A photograph that failed is not a failed check.** A failed check is about the pills and has a
  correction to try; a capture that failed is about the phone, and the only useful offers are
  another go and the way out. They are separate screens on purpose, and the dose can be cleared
  from either.


**One continuous wizard.** Every step runs inside setup rather than sending the user out to
another screen and expecting them back. That round trip is what made rotation restart the flow.

1. **DOSED: what it is, then the permissions.** They were last, three steps after the
   walkthrough that photographs every pill, so on a fresh install the camera was guaranteed to be
   denied at the moment that screen asked for it, and the app died on the spot (crash,
   2026-12-03). **The icon is on that screen**, above the words, so the app named in the
   system's dialog is something already in front of you.

   **The whole screen is the icon, the words, and one button.** It used to open the dialogs by
   itself, report each refusal in a banner underneath, and carry a line explaining that it did
   so; **Next** sat below all of that and led on whatever had been answered. Three of those four
   things were text to read before the app had done anything, and somebody who needs this app may
   have trouble with text they do not need (user, 2026-12-04). So:

   - **The permissions are required.** Somebody who refuses them does not want this app, so there
     is nothing to report and nothing to word carefully: the button asks again.
   - **It asks on a tap, not on its own.** The tap is what says the screen has been read, and
     Android only shows the dialog twice.
   - **Granting it is the way on.** The button reads **Grant Permissions**, and the moment
     nothing is missing the medicines step opens by itself. There is no Next to find.
   - **Once Android has stopped asking**, which it does after two refusals, the same button
     becomes **Open Settings**, which is the only route left.
   - The lock-screen alarm and the exact-alarm grant are special access rather than runtime
     permissions, so no dialog asks for them and they do not stand between anybody and their
     medication list. Today reports those two, with the system page that grants each.

   **It opens on what the app is for, not on how it works.** The old copy opened on the mechanism
   and somebody reading it still did not know what they had installed (user, 2026-12-04). The
   words are:

   > DOSED is an AI enabled medication reminder. It uses your phone's camera to verify you have
   > dosed correctly. To do that it needs permission to use a few of your phone's features.
   >
   > DOSED is not a secure app and does not comply with HIPAA. If you feel your medication list
   > should be secured, do not use DOSED.

   The second paragraph is body text at full weight, not a greyed footnote. Somebody whose
   medication list must not be readable needs to know that before they type it in.

   **DOSED is upper case everywhere, with no exceptions** (user, 2026-12-04). The launcher
   label, the build badge, the confirmation screen's **You DOSED**, and the verb about the person
   as well: "DOSED late" on Today, in History and on the pill box, "4 DOSED" in its summary. The
   earlier rule kept the verb in sentence case on the grounds that it was about the person rather
   than the app. It is one word to read either way, and two spellings of it are a reason to
   wonder which is meant.
2. **Caregiver**: their name and their mobile number, and nothing else. The step is titled
   **Caregiver** and the button says **Next**. Everything about who gets told is configured here
   and nowhere else during setup. It is editable afterwards in Settings, and the data model holds
   a list even though setup asks for one, so adding a second later is not a schema change. There
   is a column for an email address and no screen asks for one: messages go by text (section 6).
   The person's own name is not asked for here either (section 6).

   **It is second, before the medicines** (user, 2026-12-04). It was fifth, after the walkthrough
   that photographs every pill, which is the longest step in setup by a distance. Somebody who
   stopped partway through had an app that alarmed and checked and told nobody, and the caregiver
   is the only thing that turns a missed dose into somebody finding out. It is two fields.
3. **Add your medications.** One step that says what is about to happen and offers the import,
   with photographing a bottle and typing one in as the fallbacks behind it. **The file picker
   does not open by itself**: landing in a system file dialog with no idea why is worse than a
   sentence of context. This is also the only place in setup where more than one way in is shown,
   because the fallbacks have to be discoverable.
4. Dose times, with drag to reschedule, which is also where a medicine or supplement is added by
   hand: photograph the bottle, or type it, and say how many are taken.
5. Reference photos, walked through one medicine at a time, opening on what they are for.
6. Home, optional.

Anything still missing is reported on Today, where the permission banners live, rather than in a
sweep at the end of setup.

- **No step exists only to be acknowledged.** No welcome screen, no "setup complete" screen, no
  step whose single button is Next. A step earns its place by asking for something or showing
  something that has to be read. Where feedback is needed, as after each reference photo, it is
  feedback inside the step with an automatic advance, not a screen to dismiss.
- **Permissions are asked at the step that needs them**, not as a block of switches up front, with
  a final sweep for anything still missing.
- **`PermissionBanners` stay on Today**, to catch anything revoked later.
- **Portrait only, and rotation must not restart the wizard.** The phone rotates with screen
  position even with rotation locked, so this has to be handled in the wizard's own state, not left
  to the system.
- **The splash screen must not invert the icon.** The old build rendered it indigo on white rather
  than cream on indigo. Check it on the device, not in the preview.

---

## 15. Data model

Room, schema **version 3**. Version 1 was the shape below written directly, with no migration
history to carry. Version 2 added a table of known networks. Version 3 drops that table and
rebuilds `places` around the connection fingerprint, because the network name and router address
it used to hold were the things that cost the location permissions.

Both are real migrations, and neither touches a medicine, a reference photograph or the log. The
one thing version 3 discards is the recorded home itself: a home stored as a name cannot be turned
into a fingerprint without standing in the house, so the row goes and the Home screen asks once
more. That is one tap, where a silently wrong home is a dose that never sounds again.

**There is no destructive fallback and there must never be one.** From the first real install
onwards, the rows it would drop are somebody's medicines and their reference photographs, and
re-taking those means photographing every pill on both faces again.

| Table | Holds | Notes |
| --- | --- | --- |
| `medications` | Name, strength, form, active | Plus the prescription detail kept verbatim: prescriber, directions, written date, day supply, refills, valid-until, and the imported source line (section 7). And **`requiresImage`** (boolean, default true), which decides whether the check expects it (sections 5 and 8). Plus the course: **`courseDays`** as the directions stated it, **`courseStartedEpochDay`** set by its first dose, and **`refillsByEpochDay`**, which is said in advance and stops nothing (section 8). |
| `med_references` | The reference photographs | One row per photo: which face, which shape, and the pill's width and length in millimetres where a card was in the frame (sections 5 and 9). Unique per medicine, shape and face, so retaking replaces and a second shape does not. |
| `lookalike_pairs` | Medicine pairs the matcher cannot separate | Checked by combined count and stated once on the medicine (section 5). |
| `dose_slots` | A dose time: name, time of day, days of week | |
| `dose_slot_items` | Which medicines, and how many of each | "1 then 2" lives here, never averaged (section 8). |
| `dose_events` | The log: slot, scheduled time, closed time, status | Plus **`clearedByHand`** (boolean), **`checkVerdict`** (text, what the check said at the time) and **`photoPath`** (text, nullable, set only on an override). Section 4. |
| `dose_lines` | Per-medicine detail for one event | What was expected, what was matched. |
| `alarm_state` | The live state of a dose in flight | Delays, retakes, waiting-for-home, next alarm, missed cutoff. **Deleted when the dose closes**, and never copied into the log, which is why the log has no column for any of it. |
| `dose_signatures` | The learned normal handful per dose time | Running mean and variance, so no past photo or feature vector is retained (section 5). |
| `places` | Home | Label and the connection fingerprint. **No coordinates, no Bluetooth address and no network name** (section 10): there is no geofence, and the name was dropped with the location permissions. |
| `organizer`, `organizer_compartments` | The pill box layout and its fill state | Section 11. |
| `caregivers` | Name, mobile number, optional email, which alerts they get | Section 6. |
| `outbound_messages` | The outbox, so a failed send retries instead of vanishing | Section 6. |

The last two are named for what they are. The old code called them `sms_recipients` and
`outbound_texts`, and kept those names because renaming a live table is a migration for no gain.
There is no live table now, so the names get to be right.

**Once the first build is installed, any schema change needs a real migration, never a destructive
fallback.** The rows it would drop are someone's medicines and their reference photographs, and
re-taking those means photographing every pill on both faces again. The standard to hold: stage a
database at the old version, run the upgrade, confirm the rows survived. That is cheap to say now
and expensive to retrofit later.

---

## 16. What is cut

| Cut | Why |
| --- | --- |
| **App lock** (PIN and biometric) | Came from the PDF's "optional biometric lock on app open". Nobody asked for it. It puts a lock between a person and their dose alarm, which is the opposite of the point. No lock, and no setting for one. |
| **Self updater** | `update/UpdateChecker.kt`, `update/UpdateInstaller.kt`, signature pinning, the manifest URL setting and `REQUEST_INSTALL_PACKAGES`. Builds go on the phone over adb from the laptop. An over the air updater for a two-install audience is a hosting problem, a keystore problem and a permission, for nothing. |
| **Travel mode** | Section 10. |
| **Watcher role, QR pairing, Firebase, FCM, Firestore** | Already gone, and they stay gone. There is no second app and no cloud. |
| **"Log anyway with a reason", partial dose, the two-strikes text** | Section 4. |
| **The late text, the taken-late follow-up** | Section 6. |
| **"Dose photos are never stored" as an invariant** | Section 4. |
| **Gemini Nano second opinion** | The Moto G 2026 does not have it. The ML Kit GenAI Prompt API is Pixel 10 and Galaxy S26 class hardware. |
| **Import review screen** | Section 7. Gone: an import lands on the dose times. |
| **Proof, evidence, verification and chain of custody language** | Section 1. |

---

## 17. Permissions

The final list. Each one has to be defended, because every permission is a dialog someone has to
understand and a thing that can be revoked later and break a dose silently.

| Permission | For |
| --- | --- |
| `CAMERA` | The dose photo. Asked at the step that needs it, never as an optional button, because CameraX then fails to bind silently. |
| `POST_NOTIFICATIONS` | The alarm. |
| `SCHEDULE_EXACT_ALARM`, `USE_EXACT_ALARM` | Dose times. `USE_EXACT_ALARM` is granted on install for a sideload. |
| `RECEIVE_BOOT_COMPLETED` | Rebuild alarms after a reboot. |
| `USE_FULL_SCREEN_INTENT` | Lock screen alarm. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Samsung and Xiaomi kill background apps aggressively; Motorola is better but not safe. |
| `SEND_SMS` | Caregiver texts and the MMS image. The worst permission to have silently denied, because then a missed dose produces silence. Audit it at every launch. |
| `INTERNET`, `ACCESS_NETWORK_STATE` | The second opinion on a failed check (section 5), and nothing else. Not used by any dose that passes. |
| `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` | Recognising the network the phone is on, by what the connection exposes about itself, and reading whether the radio is on. Both are granted on install and neither is a location permission. **The app holds no location permission of any kind** (section 10). |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | `HomeMonitorService`, only while a dose is held for home. |

**Dropped:** `REQUEST_INSTALL_PACKAGES`, with the self updater. That is the only one.

**No `CALL_PHONE`.** The Call caregiver button uses `ACTION_DIAL`, which opens the dialer with the
number in it and lets the user press call.

**Every declared permission must have code behind it, and every permission the code needs must be
requested.** An audit of the old build found four permissions declared but requested nowhere, and
one, `BLUETOOTH_CONNECT`, with no code behind it at all. The worst of the four was `SEND_SMS`:
texts failed, the outbox retried and gave up, and nobody was ever told, so a missed dose produced
silence indistinguishable from a dose taken on time. Run that audit before every build that goes
on the phone.

---


**Three were dropped on 2026-11-30 because nothing used them**, which is the same audit finding
the previous build was taken apart for. `VIBRATE` is for the Vibrator API; the alarm vibrates
because its channel says to, and the system performs that. `WAKE_LOCK` is for holding the CPU
awake; the alarm path never does, since an exact alarm wakes the phone itself and the camera
keeps the screen on with a window flag. `ACCESS_NOTIFICATION_POLICY` is for changing Do Not
Disturb, which the app never does: the channel is an alarm channel and the system decides what
that gets through.

The rule this restates: **a permission goes in the manifest when code needs it, and comes out the
moment that code does.**

## 18. Building it

**This is a new app, built from this document.** The previous implementation is scrapped. There is
no install to upgrade and no data to preserve, so nothing here has to accommodate what came before.

The earlier attempt reached 14,029 lines of Kotlin and a build on the phone, and it is being thrown
away because three generations of spec were live in it at once, which is the condition this
document exists to end. Its code is a reference, not a foundation. Read it when a decision here is
unclear, never to inherit a decision it made.

### What is worth carrying over

Two files, and only because they are proven rather than merely written. Both are pure Kotlin with
no Android imports, so they copy straight in:

| From the old repo | Why |
| --- | --- |
| `domain/PrescriptionParser.kt` | It parses the real MyChart export correctly: six medicines, right strengths, right split dose. It is the only part of the old app shown to work on real data. |
| `test/.../PrescriptionParserTest.kt` | The 22 cases that hold it to that. |

Everything else gets written fresh. The old `vision/` package (quality gate, segmenter, histogram
embedder, matcher, dose signature, auto-capture gate) is worth **reading** before writing the new
one, because its primitives and their tests encode real failures found on a device, but section 5's
rules are different enough that porting it wholesale would import the old verdict model with it.

### Project shape

- Package `com.dosed`, which the old constraint no longer blocks: it was kept as `com.pillcheck`
  only because renaming meant a fresh install, and a fresh install is now the plan.
- Kotlin, Jetpack Compose, Material 3. Min SDK 29, target current.
- Room at schema version 6, with a real migration for every step and no destructive fallback
  (section 15). The upgrade to 6 is the first that does more than add columns, because the unique
  index on `med_references` had to be rebuilt, and it is the first with a staged-database
  migration test. CameraX. DataStore. WorkManager. AlarmManager with exact
  alarms. ML Kit text recognition for bottle labels. PDFBox-Android for the import.
- Hand-rolled dependency graph, as the old one had: alarm receivers, a foreground service and a
  worker all need the same singletons from outside any activity, and twenty lines of `by lazy` on
  the Application do that with less machinery than a framework.
- **No** Play Services location, no biometric library, no Firebase, no companion app.
- Keep the logic that has to be right in pure Kotlin with no Android imports, and test it. On the
  old build that was the only layer verifiable without a phone, and it is why 165 tests meant
  something.

### The work

Not a phased plan. This is the whole thing, and the only ordering that matters is the dependencies
at the end.

- **Scaffold**: project, dependency graph, navigation, Room at version 1, the per-ABI split, and the
  tag on the icon and label (section 19).
- **Import**: the parser carried over, PDF text extraction, bottle-label OCR, and the dose times
  that edits what came back. Scoped to the medication list section only (section 7).
- **Medicines and the schedule**: the medicine detail screen, all dose times on one screen with
  drag between them and between the two contents groups, as-needed, lapsed courses (sections 7, 8).
- **Reference photos**: the walkthrough, per-form wording, both faces, retake-replaces (section 9).
- **Alarms**: the dose timeline, the ongoing notification and its three actions, Doze survival,
  reschedule on boot and clock change, the missed cutoff (section 3).
- **The camera and the check**: auto capture, then section 5 in full. Match the pile, generous
  identity, strict quantity both ways, elimination with its boundary, the leftover test, named
  problems, the repeated-failure escalation, the demoted signature.
- **Clearing a dose**: the override, the no-camera escape hatch, the no-image dose, writing the
  photo on an override only (section 4).
- **The caregiver**: name, number, optional email in setup; the five messages and only those; the
  outbox with retries; the Call button labelled with their name (section 6).
- **Home**: Wi-Fi identity at the alarm, the callback and the 15 minute check while held, the Wi-Fi
  off prompts, manual "I'm home" (section 10).
- **Settings**: every value in section 13, with its default and its range.
- **History and export**: the day log, CSV and PDF, override photos at their retention (section 12).
- **The organizer check**: section 11.
- **Setup**: one continuous wizard, portrait, rotation-safe, permissions asked first and at the step that
  needs them (section 14).

**Dependencies.** The MMS spike (section 6) decides whether a text can carry the image at all, so
run it before the caregiver work; it is throwaway code and the first thing worth finding out. The
two contents groups decide what the matcher's expectation contains, so they come before the check.
The local matcher comes before the second opinion, because the second opinion is only ever
consulted on a local failure and cannot be evaluated without one. Nothing else has an order.

**The photo corpus comes before the check.** Real images on the laptop, shot on the phone, with
ground truth: both faces of each enrolled medicine as references, then dose photos covering a pass,
two deliberately overlapped pills that should read You Dosed, a pill from the wrong bottle to be
caught, an overcount, and a white tablet on a white counter. Without it the check gets developed by
guessing on a phone instead of tested in pure Kotlin, which is how the thresholds ended up
unvalidated last time.

**Prove on the phone.** None of the following was ever verified on the old build, which is how it
drifted: the dose check end to end, a dose cleared by hand, a dose cleared with the camera
permission revoked, each caregiver message arriving, an inhaler-only dose clearing with no camera,
two deliberately overlapped pills reading as You Dosed, a pill from the wrong bottle being caught,
alarms firing in Doze, the missed cutoff, the Wi-Fi off notification while a dose is held, and the
organizer check against a real pill box. A green build and a passing test suite are not any of
these.

---

## 19. How this gets built

From `SPEC-MODIFICATIONS.md` section 10, unchanged and still binding.

- **Do the device work directly.** Build, install, read logcat. Do not hand over commands to run.
- **Ask rather than assume.** This is medication. If something is not clear, ask.
- **Approval before implementation.** Compile the issues, discuss the solution, then build. Never
  build, install or bump the tag without an explicit go ahead.
- **Short responses.**
- **Batch builds.** Accumulate changes and push when a set of issues is addressed, not per change.
- **Build tags are `bc`, and the first one is `bc001`.** Only a build that actually reaches the
  phone gets a number, and a number is never reused, including for a one line fix re-pushed over
  the same build. A build that never left the machine was never a candidate for anything. The tag
  lives in `app/build.gradle.kts` as `buildCandidate`, and drives `versionCode` (its digits, so
  `bc001` is 1), the version name suffix, and the launcher label. Regenerate the icon badge with
  `python tools/make_launcher_icons.py bcNNN`.
- **The tag is a code concern only.** Spec and documentation work never touches it.
- **`versionCode` only ever climbs.** Android refuses to install a lower version code over a higher
  one, and the only way past that refusal is an uninstall, which from the first real install
  onwards means deleting the database and every reference photograph. Never move the tag backwards.
- **The tag is on the icon on purpose.** Sideloaded means no store listing and no version anywhere
  in the launcher, so the badge and the label are the only places it is visible on the phone, which
  is what makes it possible to say which build produced which piece of feedback.

### The device

Moto G 2026, wireless debugging. The port changes whenever wireless debugging is toggled.

```
adb connect 192.168.0.104:35307
./gradlew installOnPhone -Pdevice=192.168.0.104:35307
```

The phone appears twice when connected, once over IP and once over mDNS, so plain `installDebug`
fails with "more than one device". That is why `installOnPhone` exists and takes `-Pdevice`.

`versionCode` only ever climbs (see the build tag note above), so from the first install onwards an
earlier candidate cannot be put back over a later one without an uninstall, which clears the
medicines and every reference photograph. Do not move backwards.

### The testing standard

Keep the logic that has to be right in pure Kotlin with no Android imports, and test it. It is the
only part that can be verified without a phone, which is why it is worth arranging the code so that
as much as possible lives there.

**But a passing test suite is not a working app, and this is the lesson that matters most here.**
The old build ended crash free, with 165 passing tests and its import step proven against the real
export, and **everything past the import step had never once been looked at on a screen.** That is
how 14,000 lines accumulated around a dose check that had never run. Nothing in section 18 counts
as finished because it compiles. It counts when it has been seen doing its job on the phone.

---

## 20. Open items

Everything else in this document is decided. These are not.

1. **How good the check has to be.** How often it may refuse a correct dose before that is
   unacceptable, and whether any missed fault is tolerable. Held open on purpose until there is a
   photo corpus to measure against, because a number picked in advance would be invented. The
   direction is settled (section 1, Which error to prefer); only the rate is not.
2. **The API key for the second opinion.** Which key the bc builds use, and a note to rotate it
   before any build leaves the developer's own device. Section 5.
3. **Whether email ever gets built.** The MMS spike in section 6 answers it. If MMS works, email
   stays specified and unbuilt until the app goes to anyone beyond the first household.
4. **Whether the running-out text goes to the caregiver by default.** Specified as on. Say if that
   is wrong.
5. **Whether override photos belong in the export.** Specified as out, on the grounds that a doctor
   wants the log. Say if that is wrong.
6. **An unsigned release build.** The release build is unsigned and there is no keystore. With the
   self updater cut this matters less, but a real release still needs one, created once and kept out
   of the repository (`*.jks` and `*.keystore` are gitignored).
7. **What the automatic split anchors to.** Two doses twelve hours apart needs one hour to measure
   from, and section 3 says no dose time is special and there is no first-dose-time setting.
   Proposed: take it from the import's directions wherever they state a time, and fall back to
   9 AM. Section 8.
8. **The gap below which a custom dose time is warned about.** Proposed: under an hour, which is
   where the windows begin to touch and where the minimum live window starts to bind. Section 8,
   and the arithmetic is section 3.

### Closed, do not reopen

- Sourcing published pill images instead of user photographs. Replaced by required reference photos.
- Per line checkbox approval before import. Replaced by importing everything and editing after.
- A setup flow made of separate navigation destinations. Replaced by one self contained wizard.
- A 30 minute delay. It is 10.
- "Pill Check" as the product name. It is Dosed.
- Matching pills that touch or lie face down. Section 5 rules on it: both faces enrolled, expected
  count used as a prior, no surface prescribed at dose time, an occlusion reported **by name** with
  the fix to try, and anything still unresolved falling through to the override rather than blocking
  the dose.
- Whether the check is allowed to be approximate. It is not. The app is expected to be correct.
- Counting the pills in the photo as part of the verdict. It is not part of it. Everything expected
  matched means done; anything else means something is wrong. Section 5.
- Two phones, a Watcher role and a cloud relay. One phone, and a caregiver with a phone number.
