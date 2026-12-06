package com.dosed.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/**
 * Reads the text of a prescription or pharmacy label and proposes medicines and dose times.
 *
 * **Everything this produces is a suggestion.** A misread dose is a dosing error, so nothing
 * here is ever applied on its own: the import screen makes them confirm each line against the
 * label, and the label stays the authority, exactly as it does for the camera check. The parser
 * marks its own uncertainty so the screen can show what to look at hardest.
 *
 * Pure Kotlin on a string, so every rule below is unit-testable without a PDF or a phone.
 */
object PrescriptionParser {

    /**
     * How long past a supply running out before a prescription is treated as finished. Six
     * months: long enough that a renewed-but-undated prescription is never dropped, short
     * enough that a course from two years ago is.
     */
    private const val STALE_AFTER_DAYS = 180L

    private val SHOWN_DATE: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

    enum class Confidence {
        /** Name, strength and a frequency were all found. */
        HIGH,

        /** Something is missing or ambiguous; they have to fill it in. */
        LOW,
    }

    data class ParsedMedicine(
        val name: String,
        val strength: String,
        val form: MedicationForm,
        /** Units taken at each dose. With [splitCounts], this is the first dose of the day. */
        val countPerDose: Int,
        /**
         * One entry per dose when the directions give different amounts at different times:
         * "1 tablet in the morning AND 2 tablets at bedtime" is [1, 2]. Null when every dose of
         * the day is the same, which is the ordinary case.
         *
         * This exists because dose one is not dose two. Carrying a single count and repeating
         * it would halve one of them, which is a dosing error rather than a rounding one.
         */
        val splitCounts: List<Int>? = null,
        /** Doses per day, or null when the directions did not say. */
        val timesPerDay: Int?,
        /** Times to propose for those doses. Empty for as-needed. */
        val suggestedTimes: List<LocalTime>,
        /** Pack size, for the pharmacy refill count. */
        val quantity: Int?,
        val asNeeded: Boolean,
        /** The line it came from, so they can check it against the label. */
        val sourceLine: String,
        val confidence: Confidence,
        val notes: List<String> = emptyList(),
        /**
         * The date the export says this prescription expired, when it says so outright.
         *
         * A medication list is a history as much as a list: one-off courses from years ago sit
         * in it alongside what is taken every morning, and nothing about the medicine itself
         * tells them apart. This is the export stating it.
         */
        val expiredOn: LocalDate? = null,
        /** When it was written, which dates an old course even without an expiry line. */
        val prescribedOn: LocalDate? = null,
        /** How many days the dispensed quantity covers. */
        val daySupply: Int? = null,
        /**
         * The number of days the directions say to take it for: "for 10 days".
         *
         * Only when the directions say so in words. Most medicines do not end, and the ones
         * that do state it explicitly; a day supply is how much was dispensed, not how long the
         * course runs, and deriving a course from it would end a chronic medicine (user,
         * 2026-12-02).
         */
        val courseDays: Int? = null,
        /** Refills still available, which multiply the supply. */
        val refills: Int? = null,
        /** The date those refills lapse: in the future, this prescription is live. */
        val refillsUntil: LocalDate? = null,
        /** Who wrote it, when the document says. Shown on the medicine, never acted on. */
        val prescriber: String? = null,
        /** The directions line verbatim, so the full sig is readable beside the medicine. */
        val instructions: String? = null,
    ) {
        /**
         * Whether this looks finished rather than ongoing, as of [today].
         *
         * An explicit expiry is taken at its word. Failing that, a prescription whose supply
         * ran out long ago and was never renewed is treated as finished: the margin is
         * deliberately generous, because wrongly dropping something current is worse than
         * leaving a stale one on screen for the user to untick.
         */
        fun looksFinished(today: LocalDate): Boolean {
            expiredOn?.let { return it.isBefore(today) }
            // Refills that have not lapsed yet say outright that this is still live, and they
            // outrank any arithmetic about when the last bottle ran out.
            //
            // A refill date that HAS lapsed says nothing either way, so it falls through to the
            // arithmetic below rather than ending the course. "3 refills before December 1,
            // 2026" is the date the pharmacy stops filling it without a new authorisation, not
            // a date the medicine stops being taken, and reading it as an end date switched off
            // every chronic medicine in a real export the day after it passed (user,
            // 2026-12-02).
            refillsUntil?.let { if (!it.isBefore(today)) return false }
            val written = prescribedOn ?: return false
            val supply = daySupply ?: return false
            val bottles = (refills ?: 0) + 1
            return written.plusDays(supply.toLong() * bottles)
                .plusDays(STALE_AFTER_DAYS) < today
        }

        /**
         * The date this prescription stops being valid, when the document states one outright.
         *
         * Only "Prescription expired on ..." counts. Two other dates are deliberately excluded:
         *
         * Supply arithmetic, because a chronic medicine is routinely dispensed thirty days at a
         * time and renewed without the export ever saying so, and a computed date would
         * silently switch its reminders off.
         *
         * A refills-lapse date, because it is about the pharmacy rather than the medicine. "3
         * refills before December 1, 2026" means the last repeat has to be collected by then,
         * not that the medicine is finished on it: an export carries that line under every
         * medicine printed below it, so reading it as an end date ended the whole list at once
         * on 2 December 2026, which is exactly the silent stop this guards against.
         *
         * A date that is wrong in that direction is a missed dose, so nothing but a stated
         * expiry is allowed to stop a reminder.
         */
        fun endsOn(): LocalDate? = expiredOn

        /** Why it was treated as finished, for the line shown beside it. */
        fun finishedReason(today: LocalDate): String? {
            if (!looksFinished(today)) return null
            expiredOn?.let { return "Prescription expired ${SHOWN_DATE.format(it)}" }
            val written = prescribedOn ?: return "Looks finished"
            return "Prescribed ${SHOWN_DATE.format(written)}, ${daySupply} day supply"
        }
    }

    data class Result(
        val medicines: List<ParsedMedicine>,
        /** Problems with the document as a whole. */
        val warnings: List<String>,
    ) {
        val isEmpty: Boolean get() = medicines.isEmpty()
        val needsAttention: List<ParsedMedicine>
            get() = medicines.filter { it.confidence == Confidence.LOW }
    }

    // A strength is the most reliable marker that a line is about a medicine at all.
    //
    // The thousands form is matched explicitly because how the comma in "1,000 mg" is read is a
    // dosing question, not a formatting one -- see [normaliseNumber]. A percentage counts as a
    // strength too: without it a 2% solution has no strength, and a line with no strength is
    // skipped as not-a-medicine, which loses a real medicine silently.
    private val STRENGTH = Regex(
        """(\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:[.,]\d+)?)\s*""" +
            """(mcg|micrograms?|milligrams?|mg|grams?|g|mls?|iu|units?|%)(?!\w)""",
        RegexOption.IGNORE_CASE,
    )

    /** A number written with thousands groups: 1,000 or 12,500.5 */
    private val THOUSANDS = Regex("""\d{1,3}(?:,\d{3})+(?:\.\d+)?""")

    /**
     * "Prescription expired on May 8, 2024." -- the export saying outright that this one is
     * finished. The strongest signal there is, and far better than inferring it from dates.
     */
    private val EXPIRED_ON = Regex(
        """prescription\s+expired\s+on\s+([A-Za-z]+\s+\d{1,2},?\s+\d{4})""",
        RegexOption.IGNORE_CASE,
    )

    /** "Prescribed December 1, 2025" -- when it was written. */
    private val PRESCRIBED_ON = Regex(
        """\bprescribed\s+([A-Za-z]+\s+\d{1,2},?\s+\d{4})""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * "for 10 days", "for the next 5 days", "x 7 days" -- the directions stating a course.
     *
     * This is the only thing that gives a medicine an end, so it is deliberately literal. An
     * export's dispensing block says nothing about it: "Day supply 90" is the size of the
     * bottle.
     */
    private val COURSE_DAYS = Regex(
        """\bfor\s+(?:the\s+next\s+)?(\d{1,3})\s+(?:more\s+)?days?\b""",
        RegexOption.IGNORE_CASE,
    )

    /** The same thing written as a multiplier: "x 7 days", "x7d". */
    private val COURSE_TIMES = Regex(
        """\bx\s*(\d{1,3})\s*(?:days?|d)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** "Day supply 90" -- how long the dispensed quantity lasts. */
    private val DAY_SUPPLY = Regex("""\bday\s+supply\s+(\d{1,4})\b""", RegexOption.IGNORE_CASE)

    /** "3 refills before December 1, 2026" -- how many are left and when they lapse. */
    private val REFILLS_BEFORE = Regex(
        """(\d{1,2})\s+refills?\s+before\s+([A-Za-z]+\s+\d{1,2},?\s+\d{4})""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * "Approved by Dr Jane Smith", "Prescriber: Jane Smith" -- whoever wrote it.
     *
     * Captured to the end of the line and then trimmed, because a name is not a shape a
     * regex can describe. It is shown and never parsed further.
     */
    private val PRESCRIBER = Regex(
        """(?:approved\s+by|prescribed\s+by|ordered\s+by|prescriber)\s*:?\s*(.{2,60})""",
        RegexOption.IGNORE_CASE,
    )

    private val LONG_DATE: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("MMMM d[,] yyyy")
        .toFormatter(Locale.US)

    /**
     * Whether a line starts a new medicine, as opposed to belonging to the one above it.
     *
     * A directions line carries a strength of its own ("take 1 tablet (25 mcg)"), so a strength
     * alone does not start a medicine -- getting this wrong truncated every medicine's block at
     * its own directions and threw away all the dispensing detail below.
     */
    private fun isMedicineLine(line: String): Boolean =
        STRENGTH.find(line) != null &&
            !DIRECTIVE.containsMatchIn(line) &&
            !NOISE.containsMatchIn(line)

    private fun dateIn(regex: Regex, text: String): LocalDate? {
        val raw = regex.find(text)?.groupValues?.get(1)?.replace(",", "") ?: return null
        return runCatching { LocalDate.parse(raw, LONG_DATE) }.getOrNull()
    }

    private val QUANTITY = Regex(
        """(?:\bqty|\bquantity|\bdisp(?:ense)?|#)\s*[:.]?\s*(\d{1,4})\b""",
        RegexOption.IGNORE_CASE,
    )

    private val TAKE_COUNT = Regex(
        """\b(?:take|use|give)\s+(half|one|two|three|four|five|a|an|\d+(?:\.5)?)\s*""" +
            """(?:x\s*)?(tablets?|tabs?|capsules?|caps?|pills?|puffs?|mls?|drops?)?""",
        RegexOption.IGNORE_CASE,
    )

    private val WORD_NUMBERS = mapOf(
        "a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
    )

    /** Sig shorthand, longest first so "bid" does not match inside a longer phrase. */
    private val FREQUENCY: List<Pair<Regex, Int>> = listOf(
        Regex("""\bfour\s+times\s+(?:a\s+)?(?:day|daily)\b""", RegexOption.IGNORE_CASE) to 4,
        Regex("""\bthree\s+times\s+(?:a\s+)?(?:day|daily)\b""", RegexOption.IGNORE_CASE) to 3,
        Regex("""\btwice\s+(?:a\s+)?(?:day|daily)\b""", RegexOption.IGNORE_CASE) to 2,
        Regex("""\bonce\s+(?:a\s+)?(?:day|daily)\b""", RegexOption.IGNORE_CASE) to 1,
        Regex("""\bevery\s+(?:12|twelve)\s+hours?\b""", RegexOption.IGNORE_CASE) to 2,
        Regex("""\bevery\s+(?:8|eight)\s+hours?\b""", RegexOption.IGNORE_CASE) to 3,
        Regex("""\bevery\s+(?:6|six)\s+hours?\b""", RegexOption.IGNORE_CASE) to 4,
        Regex("""\b(?:qds|qid)\b""", RegexOption.IGNORE_CASE) to 4,
        Regex("""\b(?:tds|tid)\b""", RegexOption.IGNORE_CASE) to 3,
        Regex("""\b(?:bds|bid|bd)\b""", RegexOption.IGNORE_CASE) to 2,
        Regex("""\b(?:od|qd|daily)\b""", RegexOption.IGNORE_CASE) to 1,
    )

    private val AT_NIGHT = Regex(
        """\b(?:qhs|nocte|at\s+night|at\s+bedtime|before\s+bed|evening)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val IN_MORNING = Regex(
        """\b(?:mane|in\s+the\s+morning|every\s+morning|morning)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val AS_NEEDED = Regex(
        """\b(?:prn|as\s+needed|as\s+required|when\s+required|if\s+needed)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val HALF = Regex("""\bhalf\b|\b0?\.5\b|\b1/2\b""", RegexOption.IGNORE_CASE)

    /**
     * A second amount joined to the first: "1 tablet ... AND 2 tablets at bedtime". The count
     * is captured, because the whole point is that it differs from the first one.
     */
    private val SPLIT_DOSE = Regex(
        """\band\b[^.]{0,40}?\b(\d+)\s*(?:tablets?|tabs?|capsules?|caps?|pills?)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * A directions line carries a strength of its own -- "take 15 ml twice daily" -- so without
     * this it is read as a medicine named "Take".
     */
    private val DIRECTIVE = Regex(
        """^\s*(?:take|use|give|apply|inject|inhale|instil|instill|swallow|dissolve)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Lines that are never a medicine, however much they look like one.
     *
     * The dispensing block of a pharmacy export is the trap: "Quantity 30 mL" carries a number
     * and a unit, so without this it is read as a medicine called Quantity.
     */
    private val NOISE = Regex(
        """\b(?:pharmacy|phone|tel|fax|address|street|road|avenue|suite|patient|dob|date\s+of""" +
            """\s+birth|prescriber|dr\.?|doctor|nhs|insurance|refills?\s+remaining|rx\s*#|""" +
            """quantity|day\s+supply|prescribed|approved\s+by|prescription\s+details|""" +
            """refill\s+details|store|www\.|http|@)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * How far below a medicine's name to look for its directions.
     *
     * They are usually on the next line, but not always: an export can put "Commonly known as:
     * Lamictal" in between, and reading only the next line then finds no dose at all, which is
     * what made every medicine in a real export import as "1 pill, frequency unknown".
     */
    private const val LOOKAHEAD = 4

    /**
     * How far ABOVE a name to look for its directions.
     *
     * Some chain labels print the sig at the top, in the largest type, with the drug name under
     * it: "TAKE 1 TABLET TWICE DAILY" and then "LEVETIRACETAM 1,000 MG". Looking only downwards
     * read that as a medicine with no frequency at all, which imports as as-needed, which is a
     * dosing error rather than a cosmetic one (user, 2026-12-04).
     *
     * Shorter than [LOOKAHEAD], because a directions line far above a name is more likely to
     * belong to the medicine above it than to this one.
     */
    private const val LOOKBEHIND = 2

    /**
     * A line that is nothing but a strength, possibly with a form word: "150 mg", "1,000 mg
     * tablet", "400mg capsule".
     *
     * Labels wrap. A narrow bottle label puts the name on one line and the strength on the next,
     * and because a strength is what marks a line as a medicine at all, both halves were being
     * skipped and the medicine vanished without a warning (user, 2026-12-04).
     */
    private val STRENGTH_ONLY = Regex(
        """^\s*(?:\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:[.,]\d+)?)\s*""" +
            """(?:mcg|micrograms?|milligrams?|mg|grams?|g|mls?|iu|units?|%)""" +
            """(?:\s+(?:tablets?|capsules?|caplets?|tabs?|caps?|pills?|softgels?|gummies|""" +
            """lozenges?|patch(?:es)?|drops?|solution|suspension|syrup|cream|ointment|""" +
            """gel|inhaler|spray|injection))?""" +
            """(?:\s*\([^)]*\))?\s*$""",
        RegexOption.IGNORE_CASE,
    )

    /** Enough letters to be a drug name, and nothing that marks it as something else. */
    private fun looksLikeAName(line: String): Boolean =
        line.count { it.isLetter() } >= 3 &&
            line.length <= 60 &&
            !DIRECTIVE.containsMatchIn(line) &&
            !NOISE.containsMatchIn(line) &&
            STRENGTH.find(line) == null

    /**
     * A name line and the strength line under it, joined into the one line the rest of the
     * parser expects. The joined line is what is kept as the source line, so what they check
     * against the label is both halves.
     */
    private fun joinWrappedStrengths(lines: List<String>): List<String> {
        val joined = mutableListOf<String>()
        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            val next = lines.getOrNull(index + 1)
            if (next != null && looksLikeAName(line) && STRENGTH_ONLY.matches(next)) {
                joined += "$line $next"
                index += 2
            } else {
                joined += line
                index += 1
            }
        }
        return joined
    }

    /**
     * @param text everything extracted from the document, in reading order
     * @param today the day to judge a prescription against; injectable so that what gets
     *   dropped is a tested rule rather than a function of the clock on the day the suite runs
     */
    fun parse(text: String, today: LocalDate = LocalDate.now()): Result {
        val warnings = mutableListOf<String>()
        if (text.isBlank()) {
            return Result(
                emptyList(),
                listOf(
                    "No text could be read from that file. If it is a scan or a photo, the " +
                        "medicines will have to be entered by hand.",
                ),
            )
        }

        val lines = joinWrappedStrengths(
            text.lines().map { it.trim() }.filter { it.isNotBlank() },
        )
        val medicines = mutableListOf<ParsedMedicine>()

        // Which lines have already been read as some medicine's directions. One sig belongs to
        // one medicine: without this, a directions line between two names would be read as the
        // directions of both, and one of the two would get the wrong dose.
        val spokenFor = mutableSetOf<Int>()

        for ((index, line) in lines.withIndex()) {
            if (NOISE.containsMatchIn(line)) continue
            if (DIRECTIVE.containsMatchIn(line)) continue
            val strength = STRENGTH.find(line) ?: continue

            // Directions sit below the drug name, but not always on the very next line. Look
            // ahead a few lines for one that actually starts with a direction verb, stopping at
            // the next medicine so one medicine's directions are never read as another's.
            var directionsAt: Int? = null
            for (step in 1..LOOKAHEAD) {
                val at = index + step
                val candidate = lines.getOrNull(at) ?: break
                val isDirective = DIRECTIVE.containsMatchIn(candidate)
                if (!isDirective && STRENGTH.find(candidate) != null) break
                if (isDirective && at !in spokenFor) {
                    directionsAt = at
                    break
                }
            }
            // Nothing below: the sig may be printed above the name instead. Stop at the medicine
            // above, whose directions these would be.
            if (directionsAt == null) {
                for (step in 1..LOOKBEHIND) {
                    val at = index - step
                    if (at < 0) break
                    val candidate = lines[at]
                    if (isMedicineLine(candidate)) break
                    if (DIRECTIVE.containsMatchIn(candidate) && at !in spokenFor) {
                        directionsAt = at
                        break
                    }
                }
            }
            directionsAt?.let { spokenFor += it }
            val directions = directionsAt?.let { lines[it] }
            val context = if (directions == null) line else "$line $directions"

            // Everything down to the next medicine belongs to this one: the dispensing block
            // sits well below the directions and carries when the prescription was written and
            // whether it has expired. Those lines are noise for the purpose of finding a
            // medicine, which is why they are skipped above, and the whole point here.
            val block = lines.drop(index + 1)
                .takeWhile { !isMedicineLine(it) }
                .joinToString("\n")

            medicines += parseLine(line, context, block, directions, strength) ?: continue
        }

        // An expired prescription is history, not a medicine to be reminded about. Dropping it
        // here keeps it out of the list entirely rather than importing it switched off, and it
        // goes quietly: the review screen lists what is being imported and nothing else.
        val expired = medicines.filter { it.endsOn()?.isBefore(today) == true }
        val stale = medicines.filter { it !in expired && it.looksFinished(today) }
        val current = medicines.filterNot { it in expired || it in stale }

        val deduplicated = current
            .distinctBy { it.name.lowercase() to it.strength.lowercase() }

        if (deduplicated.isEmpty()) {
            warnings += "No medicines were recognised. Check it is a prescription or a pharmacy " +
                "label, or add them by hand."
        }
        // Nothing is said about either list. An expired prescription is not a medicine, so it
        // is skipped the way a blank line is skipped, and the review screen shows only what is
        // being imported (user, 2026-11-29).
        if (deduplicated.any { it.confidence == Confidence.LOW }) {
            warnings += "Some lines were only partly understood. Check every one against the " +
                "label before saving."
        }
        return Result(deduplicated, warnings)
    }

    private fun parseLine(
        line: String,
        context: String,
        block: String,
        directions: String?,
        strength: MatchResult,
    ): ParsedMedicine? {
        val name = line.substring(0, strength.range.first)
            .trim()
            .trim('-', '*', '•', ':', '.', ',')
            // Drop a leading list number: "1. Metformin" -> "Metformin"
            .replace(Regex("""^\d+\s*[.)]\s*"""), "")
            .trim()
        if (name.length < 2 || name.length > 60) return null
        if (!name.any { it.isLetter() }) return null

        val strengthText = "${normaliseNumber(strength.groupValues[1])} " +
            normaliseUnit(strength.groupValues[2])

        val notes = mutableListOf<String>()
        val saysAsNeeded = AS_NEEDED.containsMatchIn(context)
        val takeMatch = TAKE_COUNT.find(context)
        val half = takeMatch != null && HALF.containsMatchIn(takeMatch.value)

        val countPerDose = when {
            half -> 1
            takeMatch != null -> parseCount(takeMatch.groupValues[1]) ?: 1
            else -> 1
        }
        if (takeMatch == null) notes += "Dose not stated; assumed 1."

        val form = when {
            half -> MedicationForm.HALF_TABLET
            takeMatch?.groupValues?.getOrNull(2)?.lowercase()?.let {
                it.startsWith("ml") || it.startsWith("drop")
            } == true -> MedicationForm.LIQUID
            takeMatch?.groupValues?.getOrNull(2)?.lowercase()?.startsWith("puff") == true ->
                MedicationForm.INHALER
            strength.groupValues[2].lowercase().startsWith("ml") -> MedicationForm.LIQUID
            else -> MedicationForm.TABLET
        }

        // A label that never says how often is not a daily medicine with a missing field: it is
        // one taken when it is needed. Treating it as as-needed keeps it out of the reminders
        // instead of inventing an hour for it, which is the one thing a schedule must not do.
        val timesPerDay = if (saysAsNeeded) null else frequencyOf(context)
        val asNeeded = saysAsNeeded || timesPerDay == null
        if (asNeeded && !saysAsNeeded) {
            notes += "No frequency on the label, so this is treated as taken when needed."
        }

        val suggestedTimes = when {
            asNeeded -> emptyList()
            timesPerDay == null -> emptyList()
            timesPerDay == 1 && AT_NIGHT.containsMatchIn(context) -> listOf(LocalTime.of(21, 0))
            timesPerDay == 1 && IN_MORNING.containsMatchIn(context) -> listOf(LocalTime.of(9, 0))
            else -> defaultTimes(timesPerDay)
        }

        val quantity = QUANTITY.find(context)?.groupValues?.get(1)?.toIntOrNull()

        // "1 tablet in the morning AND 2 tablets at bedtime" is one prescription with two
        // different amounts, and this carries only one. Taking the first count and calling it
        // confident would halve the evening dose silently, so say so instead.
        val splitMatch = SPLIT_DOSE.find(context)
        val secondCount = splitMatch?.groupValues?.get(1)?.toIntOrNull()
        val split = splitMatch != null
        val splitCounts = if (secondCount != null && secondCount != countPerDose) {
            listOf(countPerDose, secondCount)
        } else {
            null
        }
        // No note when the amounts are known: the summary already reads "1 then 2, twice a
        // day", and saying it twice is noise.
        if (split && splitCounts == null) {
            notes += "Different amounts at different times."
        }

        val confidence = when {
            split -> Confidence.LOW
            timesPerDay != null && takeMatch != null && !asNeeded -> Confidence.HIGH
            asNeeded && takeMatch != null -> Confidence.HIGH
            else -> Confidence.LOW
        }

        return ParsedMedicine(
            name = name,
            strength = strengthText,
            form = form,
            countPerDose = countPerDose,
            splitCounts = splitCounts,
            // A split direction is two doses a day by definition, whatever the frequency words
            // did or did not say.
            timesPerDay = if (splitCounts != null) splitCounts.size else timesPerDay,
            suggestedTimes = suggestedTimes,
            quantity = quantity,
            asNeeded = asNeeded,
            sourceLine = line,
            confidence = confidence,
            notes = notes,
            expiredOn = dateIn(EXPIRED_ON, block),
            prescribedOn = dateIn(PRESCRIBED_ON, block),
            daySupply = DAY_SUPPLY.find(block)?.groupValues?.get(1)?.toIntOrNull(),
            // Read from the directions, never from the dispensing block below them.
            courseDays = courseDaysIn(context),
            refills = REFILLS_BEFORE.find(block)?.groupValues?.get(1)?.toIntOrNull(),
            refillsUntil = REFILLS_BEFORE.find(block)?.groupValues?.get(2)
                ?.replace(",", "")
                ?.let { raw -> runCatching { LocalDate.parse(raw, LONG_DATE) }.getOrNull() },
            prescriber = prescriberIn(block),
            instructions = directions?.trim()?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * The course length the directions state, if they state one at all.
     *
     * Bounded at a year: a three-digit number of days that is not a course is a misread, and a
     * misread course would stop a medicine. Out of range reads as no course stated, which is the
     * answer that keeps reminding.
     */
    private fun courseDaysIn(context: String): Int? {
        val stated = COURSE_DAYS.find(context)?.groupValues?.get(1)
            ?: COURSE_TIMES.find(context)?.groupValues?.get(1)
            ?: return null
        return stated.toIntOrNull()?.takeIf { it in 1..365 }
    }

    /** The name after "approved by" and friends, tidied of the punctuation around it. */
    private fun prescriberIn(block: String): String? =
        PRESCRIBER.find(block)
            ?.groupValues
            ?.get(1)
            ?.trim()
            ?.trimEnd('.', ',', ';')
            ?.trim()
            ?.takeIf { candidate -> candidate.length >= 2 && candidate.any(Char::isLetter) }

    private fun parseCount(raw: String): Int? {
        val lower = raw.lowercase()
        WORD_NUMBERS[lower]?.let { return it }
        if (lower == "half") return 1
        return lower.toDoubleOrNull()?.let { if (it < 1.0) 1 else it.toInt() }
    }

    private fun frequencyOf(context: String): Int? {
        FREQUENCY.forEach { (pattern, perDay) ->
            if (pattern.containsMatchIn(context)) return perDay
        }
        if (AT_NIGHT.containsMatchIn(context) || IN_MORNING.containsMatchIn(context)) return 1
        return null
    }

    /** Spread through waking hours; they can move them afterwards. */
    fun defaultTimes(timesPerDay: Int): List<LocalTime> = when (timesPerDay) {
        1 -> listOf(LocalTime.of(9, 0))
        2 -> listOf(LocalTime.of(9, 0), LocalTime.of(21, 0))
        3 -> listOf(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(20, 0))
        4 -> listOf(LocalTime.of(8, 0), LocalTime.of(12, 0), LocalTime.of(16, 0), LocalTime.of(20, 0))
        else -> emptyList()
    }

    /**
     * A comma separates thousands in "1,000" and decimals in "0,5", and 1,000 mg is a thousand
     * times 1 mg. Three digits after the comma is what tells them apart, so the difference gets
     * decided here once rather than guessed at every call site.
     */
    private fun normaliseNumber(raw: String): String =
        if (THOUSANDS.matches(raw)) raw.replace(",", "") else raw.replace(',', '.')

    private fun normaliseUnit(unit: String): String {
        val lower = unit.lowercase()
        return when {
            lower == "mcg" || lower.startsWith("microgram") -> "mcg"
            lower == "mg" || lower.startsWith("milligram") -> "mg"
            lower == "g" || lower.startsWith("gram") -> "g"
            lower.startsWith("ml") -> "ml"
            lower == "iu" -> "IU"
            lower.startsWith("unit") -> "units"
            else -> lower
        }
    }
}
