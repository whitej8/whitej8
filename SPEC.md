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

**Every dose time carries equal weight.** There is no first dose of the day, no anchor dose and
no limit on how many a prescription calls for: the day is a ring of dose times, each sized by its
neighbours. The gap that sizes the first dose of a day is the one back to the last dose of the day
before, which is the same rule as every other dose and not a special case.

Every number below is a setting (section 13); defaults are shown.

```
T - early window     the dose can be cleared from here
T                    alarm sounds: "9:00 AM, take 4 pills"
T + 10 min           alarm sounds again
every 10 min after   alarm sounds again
missed cutoff        alarm stops, dose closes as Missed, caregiver told
```

**The cutoff is measured back from the next dose, not forward from this one.** That is what lets
the window stretch to fit the schedule instead of imposing one shape on every prescription.

| Gap to the next dose | A dose is missed |
| --- | --- |
| At least the lead (default 4 h) | That long before the next dose |
| Less than the lead | After **three quarters** of the gap |

**Early window** = a quarter of the gap back to the previous dose, capped (default 60 min).

The second row and the early window are **the same rule seen from both ends**: three quarters of
the gap for this dose plus a quarter of it for the next one's opening add to exactly the gap, so
the windows meet and never overlap. One photo can never clear two doses.

Worked out, with the defaults:

| Schedule | Window per dose |
| --- | --- |
| 9 AM and 9 PM | 8 h. The morning dose closes at 5 PM, the evening one at 5 AM. |
| Once daily | 20 h, so someone out all day can still take it when they get in. |
| Four a day, 6 h apart | 2 h each. |
| 9:00 and 9:40 | 30 min, and the first closes exactly as the second opens. |

Two bounds keep it honest. **Never past the next dose's own opening.** And **never shorter than the
minimum live window** (default 15 min), because a dose nobody can clear because its window shut
before they reached the camera is worse than two windows that touch. That floor binds only for
gaps under about an hour, and in the narrow band just above the lead where a fixed margin leaves
almost nothing.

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
- **Pill counts** come down **at the dose**, on Taken and on Cleared by hand, never on Missed,
  because that is when a pill is actually consumed. Filling the organizer consumes nothing: it
  moves pills from the bottle to the box. See section 12.

### Reminder actions

The alarm is an ongoing high priority notification with no dismiss action. On Android 14 and above
a user can swipe an ongoing notification away, so its `deleteIntent` re-posts it at once.

| Action | Effect |
| --- | --- |
| Take now | Opens the camera. This is the primary action and it is what tapping the notification body does. |
| Delay | Quiet for one alert delay, then it sounds again. Repeatable until the cutoff. |
| Take at home | Shown only when away from home. Holds the alarm, which then sounds again every 4 hours while still away rather than going silent until arrival. See section 10. |
| No response | Treated as Delay. |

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
| **Something's not right** | The specific problem is shown over the live preview, with the one change that would fix it. Retaking is automatic once the picture actually changes. Alongside it, and from the first failure, sits **I checked, these are right**. |
| **I checked, these are right** | Dose closes as Cleared by hand. The photo and what the check said are sent to the caregiver. See section 6. |

There is no retake quota before the override appears. Making someone fight the camera twice
before letting them out is that recoverable cost charged twice over.

**Those three phrases are the wording, not a paraphrase of it.** A pass reads **You Dosed**, a
failure reads **Something's not right**, and the override button reads **I checked, these are
right**. The override is written in the person's own voice because it is an assertion, not a skip:
a button that says only "anyway" reads as a way past the check, where this one says what the person
is vouching for. Where this document names one of the three it uses these words, and the UI uses no
others.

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
dose screen shows **I checked, these are right** with no capture, and the text to the caregiver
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
| **Something's not right** | Anything else | What could not be matched, by name where there is a name, and the one change that would fix it. Retake, and **I checked, these are right**. |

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
   expects is a failure, named outright: **"2 Metformin matched, 1 expected."**
2. **A medicine that belongs to another dose.** Matching runs against the **whole enrolled set**,
   not just this dose's expectations. It costs nothing extra and it produces the most useful
   sentence in the app: **"Metformin is not in the 9 PM dose."** That tells the user what to put
   back and where it belongs, which is more than any other error message manages.
3. **Something enrolled nowhere.** Material that no match and no elimination accounts for reads as
   **"Something here is not one of your medicines"**, and then **"Take it out"**. Least likely of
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
  the dose can be cleared by hand, promote **I checked, these are right**, and show
  **Call <caregiver>**.
- **The button says "Call" and then the caregiver's name**, taken from what was saved in setup,
  never the word "caregiver". Someone
  who has failed three photos in a row does not need a role title. It opens the dialer with the
  number already in it, through `ACTION_DIAL`, so it needs no permission and they press call
  themselves. It also sits in the menu permanently, not only after a failure.
- **The override is on screen from the first failure**, never behind a retake quota.
- **Never loop silently.** Auto capture re-arms only once the picture has actually changed, so a
  motionless phone cannot fire twice at the same bad frame.

### Requirements

- **Identify pills against the enrolled set**, which is small and closed, typically five to ten
  medicines. This is a nearest neighbour problem over a handful of classes, not open world
  recognition.
- **Match per medicine, in the quantity expected.** Two Atorvastatin means two matches, not one
  match and a count.
- **Name what is missing.** "Metformin not matched." "Only 1 of 2 Atorvastatin matched." Never "a
  pill is missing". Counting *matches* is fine, because matching is the reliable operation. Counting
  pills in the photo is not.
- **Every failure names the one change that would fix it**, in the same breath as the problem. An
  overcount is followed by "Put one back", an unaccounted-for object by "Take it out", a dark frame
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
- **Face down is normal.** Reference capture takes both sides of each pill (section 9), so either
  face matches.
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

**Absolute size is not a matching term, and this follows from section 5's own rules.** The old
build used size as a fraction of palm width, which cancelled camera distance. Nothing asks for a
palm any more, and a reference photo is one pill alone on a dark surface at an unknown distance, so
there is no scale reference at either end. Absolute size is simply not available. What is available
is the ratio between regions **within one frame**, and that is used only as a tiebreaker among the
medicines this dose expects, never in the distance.

The consequence has to be stated rather than discovered: **two medicines identical in colour and
shape but different in size cannot be told apart.** That is not a new failure mode, it is the
lookalike case, and the existing mechanism handles it: they become a lookalike group, checked by
combined count, with the warning stated once on the medicine. If that ever proves too coarse, the
fix is a known object in the reference shot, which is one-time friction at setup rather than
friction at every dose.

**Distance**, the old weights renormalised after dropping absolute size:

| Term | Weight |
| --- | --- |
| Embedding | 0.61 |
| Colour | 0.28 |
| Aspect ratio | 0.07 |
| Circularity | 0.04 |

Distance to a medicine is the **best** distance across all of that medicine's reference photos,
since either face may be the one showing.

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

**Gates before any of it** *(all carried)*: mean luma at least **45**, no more than **10%** clipped
highlights, Laplacian variance at least **110**. Exposure is checked **first**, because finding the
pills needs light and the old build reported "can't see the medicines" for a frame that was simply
too dark.

**Finding regions** *(all carried)*: keep regions between **0.15%** and **25%** of frame area, at
Lab ΔE **18** from the estimated background colour, aspect ratio above **0.18**. Treat a region as
two touching pills when it is **1.9×** the expected single-pill area **and** its circularity is
below **0.70**. Both conditions are needed: on area alone a lone capsule reads as two tablets stuck
together, which the old build got wrong.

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
3. **It may clear a failure or correct what the failure says.** "Metformin not matched" becoming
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

### Auto capture

The camera takes the photo by itself once the pills are in frame, in focus and steady for about a
second. No shutter tap, no confirm step. The screen is held on while the camera is open, because
the user is handling pills and not touching the phone. Results draw over the live preview.

---

## 6. The caregiver

There is no second app, no account and no server, and nothing about the caregiver path touches
the network. The caregiver is a phone number. (The check may consult a cloud model on a failed
dose, section 5; that is a separate path and it never carries a caregiver's details.)

### When a message goes out

**Only when a dose has an unresolved problem.** A dose that passes its check sends nothing.

| Event | Message | Image |
| --- | --- | --- |
| Dose cleared by hand (override) | "Alex: 9:00 PM dose cleared without a passing check", then what the check said: "Metformin not matched", or "Something here is not one of your medicines" | Yes |
| Dose cleared by hand, no capture possible | "Alex: 9:00 PM dose cleared, no photo, camera unavailable." | No |
| Dose missed at the cutoff | "Alex: 9:00 AM dose missed." | No |
| Still not taken and still away | "Alex: 9:00 AM dose not taken, 8 hours, still out." | No |
| A medicine needs reordering | "Alex: Metformin, 18 left in the bottle." | No |

**Every message says who it is about, in its first words.** A caregiver may be looking after more
than one person, and "9:00 AM dose missed" tells them a dose was missed without telling them whose.
So the name leads the body of every message, and where the channel carries a subject it reads
**"Dosed: Alex"** (MMS has a subject field; a plain text has none, which is why the name cannot live
only there). A message is read on a lock screen among other notifications, so the name has to be in
the part that shows without opening anything.

**The name is the person's own, asked once**, in setup beside the caregiver (section 14, step 6) and
editable in Settings. It is the only thing the app needs their name for. It goes to the caregiver's
phone and nowhere else: the second opinion (section 5) sends the photo, the expectation and the
verdict, and no name, and nothing about any of this reaches a network otherwise.

**The caregiver gets the problem, not the correction.** The sentence that tells the person at the
camera what to change ("Put one back") belongs to them and stops there: sending a correction to
someone in another house is an instruction to a person who cannot act on it.

The reorder message is in because ordering a refill is exactly the kind of correction the
caregiver exists to make. It is configurable per caregiver and on by default.

The away message exists because a dose held by Take at home can legitimately stay open for hours,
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
messages are about, above.

| Field | Required | Why |
| --- | --- | --- |
| **Name** | Yes | Not decoration. It is what the Call button on a failed check is labelled with, so someone stuck at the camera reads a person's name rather than the word "caregiver". |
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
  can usefully judge, so there is no approval pass. Corrections happen afterwards on the review
  screen.
- **Expired prescriptions are left out entirely**, not imported and switched off. The parser reads
  the export's own dating lines (expiry, prescribed date, day supply, refills-before) and drops
  finished courses, reporting how many it dropped.
- **Supplements and over the counter items are asked for** alongside prescriptions. They are in
  the same handful, so leaving them out makes the pill count wrong at every dose. So wherever the UI
  offers to add one it reads **"Add a medicine or supplement"**: "medicine" and "medication" both
  exclude the vitamins and supplements this app has to count, and a list that quietly excludes them
  gets the handful wrong.
- **A bottle label is a way in**, read on device with ML Kit text recognition, through the same
  parser.
- **Thousands separators and percentages are dosing facts.** `1,000 mg` is a thousand milligrams.
  A `2 %` solution has a strength.
- **The prescriber and the directions are kept**, verbatim, not parsed and discarded.
- **Import is reachable from the menu** after the first import, not pinned to the main flow.

### The import review screen

Everything is already selected, and every row is editable.

**What a row is checked against is the imported line itself**, shown verbatim beneath it. The
import is a copy of the prescription, so there is nothing more authoritative to compare it to and
usually no bottle in the room. The only error this screen exists to catch is a **parse** error:
the line said one thing and the app read another. That is why the source line is kept character for
character, and it is the one thing on this screen that cannot be edited.

**The checkboxes come off.** They were removed from the schedule step and left here, and the
question of whether they should also go was never settled. They go. The case for keeping them was
dropping a line that is not a medicine at all, and that is served better by a per-row delete than
by a checkbox, because a delete says what it does and a checkbox needs guessing at.

**Mind the status bar inset.** The old build clipped this screen's title ("6 medications found" cut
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

- **It opens from a hamburger at the top left of Today** and is a screen of its own, not a panel
  over the day.
- **Two editing destinations come first**, each with its own screen: **Doses**, which is the dose
  times and what is in each, and **Medications**, which is the list, every row opening that medicine
  to be edited. Every medicine as its own menu entry was the earlier design and is dropped: it put
  six rows of one kind of thing above every other destination, and the menu stopped reading as a
  menu.
- Also in it: reference photos, organizer, history, export, home, settings, and
  **Call <caregiver>** (section 5), the call pinned to the foot of the screen.
- It is a menu of destinations, not a menu of choices, which is why it does not break principle 4.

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

**Only a stated expiry or refills-lapse date may stop a reminder.** Supply arithmetic may not,
because a chronic medicine dispensed 30 days at a time and quietly renewed looks identical to a
finished course, and switching off a live reminder is a missed dose.

A lapsed course is announced on Today with a one-tap **It has been renewed** that re-arms its
alarms immediately.

---

## 9. Reference photos

Required. The check needs them, so they are not optional and not skippable for a medicine that is
in a dose.

- **The user is walked through taking them**, one medicine at a time, with a success step and
  automatic advance to the next. Not a list to keep revisiting.
- **Instructions are specific and change by form.** "Please place 1 pill on a dark surface", then
  "Now turn it over". Liquids, inhalers, creams and anything else get their own wording. Not every
  medicine is a pill.
- **Both faces, every medicine.** This is what makes a face-down pill matchable at dose time.
- **No counts anywhere.** Never "1 of 10". It implies a target and the number is meaningless.
- **Button copy names the job, not the mechanism.** "Set up dose", "Complete dose". Never "take an
  image", never "needs image".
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
| The alarm fires | Read which Wi-Fi network the phone is on. On the home network, the alarm behaves normally and Take at home is not offered. Not on it, and Take at home is. |
| While a dose is held for home | A network callback fires the moment the phone joins a network, which is the fast path and costs nothing because the radio is already on. A **15 minute timed check** is the backstop for a callback that was missed or never registered. |

Both are a read of the connection the phone already has. No scan, no location fix, no coordinate.

- **Home is matched by router ID**, not network name, so a neighbour's identically named network
  does not count.
- **No coordinates are read or stored.** Latitude, longitude and the radius existed only to draw a
  circle for the geofence to watch. Keeping someone's address for no purpose would be worse than
  pointless. The home screen says as much in those terms: "Dosed reads which Wi-Fi network the
  phone is on, and uses that alone to tell when you are home. No location data is read or kept."
- **Home can be changed by hand at any time, to the network the phone is on now.** The home screen
  asks "Are you travelling?", names the network it can see, and offers **Set this as home**. There
  is one home at a time, so a new one replaces the old and the screen says which. Today carries the
  same offer as a row, because away from home is exactly when it is wanted and the menu is two taps
  further off.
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
- **If no home is set, Take at home is hidden.** Take now and Delay still work.
- `HomeMonitorService` runs only while a dose is actually held for home, hosts the callback (an
  unhosted callback dies when the process is frozen), and stops itself the moment nothing is
  waiting. The timed check cancels itself the first time it finds nothing waiting.
- Home Wi-Fi and router ID never leave the phone. No text ever carries anything about location.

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
  network settings. With Wi-Fi off, Take at home is simply not offered and the alarm behaves as an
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

- **The total comes down at the dose**, on Taken and on Cleared by hand, never on Missed.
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
| Missed lead before the next dose | 4 h | 1 to 12 h | Section 3. Under this gap, three quarters of the gap is used instead |
| Minimum live window | 15 min | 5 to 120 min | The floor a dose always gets, however close the next one is |
| Early window cap | 60 min | 0 to 240 min | A quarter of the gap, up to this |
| Home reminder offset | 5 min | 0 to 60 min | After rejoining the home network |
| Held dose re-alarm | 4 h | 1 to 12 h | How often a dose held by Take at home sounds again while still away |
| Away alert to the caregiver | 8 h | 1 to 24 h | How long a held dose goes untaken before the caregiver is told |
| Home network check | 15 min | 5 to 60 min | How often the Wi-Fi network is read while a dose waits for home |
| Auto capture hold | 1 s | 0.2 to 5 s | How long the pills must be steady before the camera fires |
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

**One continuous wizard.** Every step runs inside setup rather than sending the user out to
another screen and expecting them back. That round trip is what made rotation restart the flow.

1. **Add your medications.** One step that says what is about to happen and offers the import,
   with photographing a bottle and typing one in as the fallbacks behind it. **The file picker
   does not open by itself**: landing in a system file dialog with no idea why is worse than a
   sentence of context. This is also the only place in setup where more than one way in is shown,
   because the fallbacks have to be discoverable.
2. Review and correct what was imported, each row against the imported line shown with it.
3. Supplements and over the counter items.
4. Dose times, with drag to reschedule.
5. Reference photos, walked through one medicine at a time.
6. **Caregiver**: name, mobile number, and an optional email, plus the name to put on the
   messages, which is the person's own and is asked here because this is the only step that needs
   it (section 6). Everything about who gets told is
   configured here, and nowhere else during setup. It is editable afterwards in Settings, and the
   data model holds a list even though setup asks for one, so adding a second later is not a
   schema change.
7. Home, optional.
8. Alarm sound.
9. Anything still missing: permissions sweep.
10. **Get Dosed**, the last button of the wizard.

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

Room, schema **version 1**. This is a new app with no existing install, so there is no migration
history to carry and no column that exists only because something used to need it. Write the
shape below directly.

| Table | Holds | Notes |
| --- | --- | --- |
| `medications` | Name, strength, form, active | Plus the prescription detail kept verbatim: prescriber, directions, written date, day supply, refills, valid-until, and the imported source line (section 7). And **`requiresImage`** (boolean, default true), which decides whether the check expects it (sections 5 and 8). |
| `med_references` | The reference photographs | One row per photo, with which face it is (section 9). |
| `lookalike_pairs` | Medicine pairs the matcher cannot separate | Checked by combined count and stated once on the medicine (section 5). |
| `dose_slots` | A dose time: name, time of day, days of week | |
| `dose_slot_items` | Which medicines, and how many of each | "1 then 2" lives here, never averaged (section 8). |
| `dose_events` | The log: slot, scheduled time, closed time, status | Plus **`clearedByHand`** (boolean), **`checkVerdict`** (text, what the check said at the time) and **`photoPath`** (text, nullable, set only on an override). Section 4. |
| `dose_lines` | Per-medicine detail for one event | What was expected, what was matched. |
| `alarm_state` | The live state of a dose in flight | Delays, retakes, waiting-for-home, next alarm, missed cutoff. **Deleted when the dose closes**, and never copied into the log, which is why the log has no column for any of it. |
| `dose_signatures` | The learned normal handful per dose time | Running mean and variance, so no past photo or feature vector is retained (section 5). |
| `places` | Home | Label, Wi-Fi name, router ID. **No coordinates and no Bluetooth address** (section 10): there is no geofence, and a paired-device signal was in the original PDF but was never built, never permissioned, and is not wanted. |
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
| **Import review checkboxes** | Section 7. |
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
| `VIBRATE`, `WAKE_LOCK` | The alarm. |
| `USE_FULL_SCREEN_INTENT` | Lock screen alarm. |
| `ACCESS_NOTIFICATION_POLICY` | Override Do Not Disturb. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Samsung and Xiaomi kill background apps aggressively; Motorola is better but not safe. |
| `SEND_SMS` | Caregiver texts and the MMS image. The worst permission to have silently denied, because then a missed dose produces silence. Audit it at every launch. |
| `INTERNET`, `ACCESS_NETWORK_STATE` | The second opinion on a failed check (section 5), and nothing else. Not used by any dose that passes. |
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`, `ACCESS_WIFI_STATE` | Reading **which Wi-Fi network the phone is on**, which Android gates behind location permission. No coordinate is ever read or stored and there is no geofence. The background flavour is needed because the check runs from an alarm with the app closed. Asked when home is set, not at first launch. |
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
- Room at schema version 1 (section 15). CameraX. DataStore. WorkManager. AlarmManager with exact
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
- **Import**: the parser carried over, PDF text extraction, bottle-label OCR, and the review screen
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
- **Setup**: one continuous wizard, portrait, rotation-safe, permissions asked at the step that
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
