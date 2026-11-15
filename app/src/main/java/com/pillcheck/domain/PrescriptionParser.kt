package com.pillcheck.domain

import java.time.LocalTime

/**
 * Reads the text of a prescription or pharmacy label and proposes medicines and dose times.
 *
 * **Everything this produces is a suggestion.** A misread dose is a dosing error, so nothing
 * here is ever applied on its own: the import screen makes her confirm each line against the
 * label, and the label stays the authority, exactly as it does for the camera check. The parser
 * marks its own uncertainty so the screen can show what to look at hardest.
 *
 * Pure Kotlin on a string, so every rule below is unit-testable without a PDF or a phone.
 */
object PrescriptionParser {

    enum class Confidence {
        /** Name, strength and a frequency were all found. */
        HIGH,

        /** Something is missing or ambiguous; she has to fill it in. */
        LOW,
    }

    data class ParsedMedicine(
        val name: String,
        val strength: String,
        val form: MedicineType,
        /** Units taken at each dose. */
        val countPerDose: Int,
        /** Doses per day, or null when the directions did not say. */
        val timesPerDay: Int?,
        /** Times to propose for those doses. Empty for as-needed. */
        val suggestedTimes: List<LocalTime>,
        /** Pack size, for the pharmacy refill count. */
        val quantity: Int?,
        val asNeeded: Boolean,
        /** The line it came from, so she can check it against the label. */
        val sourceLine: String,
        val confidence: Confidence,
        val notes: List<String> = emptyList(),
    )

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
    private val STRENGTH = Regex(
        """(\d+(?:[.,]\d+)?)\s*""" +
            """(mcg|micrograms?|milligrams?|mg|grams?|g|mls?|iu|units?)\b""",
        RegexOption.IGNORE_CASE,
    )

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
     * A directions line carries a strength of its own -- "take 15 ml twice daily" -- so without
     * this it is read as a medicine named "Take".
     */
    private val DIRECTIVE = Regex(
        """^\s*(?:take|use|give|apply|inject|inhale|instil|instill|swallow|dissolve)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Lines that are never a medicine, however much they look like one. */
    private val NOISE = Regex(
        """\b(?:pharmacy|phone|tel|fax|address|street|road|avenue|suite|patient|dob|date\s+of""" +
            """\s+birth|prescriber|dr\.?|doctor|nhs|insurance|refills?\s+remaining|rx\s*#|""" +
            """store|www\.|http|@)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * @param text everything extracted from the document, in reading order
     */
    fun parse(text: String): Result {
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

        val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
        val medicines = mutableListOf<ParsedMedicine>()

        for ((index, line) in lines.withIndex()) {
            if (NOISE.containsMatchIn(line)) continue
            if (DIRECTIVE.containsMatchIn(line)) continue
            val strength = STRENGTH.find(line) ?: continue

            // Directions often sit on the line below the drug name.
            val following = lines.getOrNull(index + 1).orEmpty()
            val context = if (NOISE.containsMatchIn(following)) line else "$line $following"

            medicines += parseLine(line, context, strength) ?: continue
        }

        val deduplicated = medicines
            .distinctBy { it.name.lowercase() to it.strength.lowercase() }

        if (deduplicated.isEmpty()) {
            warnings += "No medicines were recognised. Check it is a prescription or a pharmacy " +
                "label, or add them by hand."
        }
        if (deduplicated.any { it.confidence == Confidence.LOW }) {
            warnings += "Some lines were only partly understood. Check every one against the " +
                "label before saving."
        }
        return Result(deduplicated, warnings)
    }

    private fun parseLine(
        line: String,
        context: String,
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

        val strengthText = "${strength.groupValues[1].replace(',', '.')} " +
            normaliseUnit(strength.groupValues[2])

        val notes = mutableListOf<String>()
        val asNeeded = AS_NEEDED.containsMatchIn(context)
        val takeMatch = TAKE_COUNT.find(context)
        val half = takeMatch != null && HALF.containsMatchIn(takeMatch.value)

        val countPerDose = when {
            half -> 1
            takeMatch != null -> parseCount(takeMatch.groupValues[1]) ?: 1
            else -> 1
        }
        if (takeMatch == null) notes += "Dose not stated; assumed 1."

        val form = when {
            half -> MedicineType.HALF_PILL
            takeMatch?.groupValues?.getOrNull(2)?.lowercase()?.let {
                it.startsWith("ml") || it.startsWith("drop")
            } == true -> MedicineType.LIQUID
            takeMatch?.groupValues?.getOrNull(2)?.lowercase()?.startsWith("puff") == true ->
                MedicineType.INHALER
            strength.groupValues[2].lowercase().startsWith("ml") -> MedicineType.LIQUID
            else -> MedicineType.PILL
        }

        val timesPerDay = if (asNeeded) null else frequencyOf(context)
        if (timesPerDay == null && !asNeeded) notes += "How often was not stated."

        val suggestedTimes = when {
            asNeeded -> emptyList()
            timesPerDay == null -> emptyList()
            timesPerDay == 1 && AT_NIGHT.containsMatchIn(context) -> listOf(LocalTime.of(21, 0))
            timesPerDay == 1 && IN_MORNING.containsMatchIn(context) -> listOf(LocalTime.of(9, 0))
            else -> defaultTimes(timesPerDay)
        }

        val quantity = QUANTITY.find(context)?.groupValues?.get(1)?.toIntOrNull()

        val confidence = if (timesPerDay != null && takeMatch != null && !asNeeded) {
            Confidence.HIGH
        } else if (asNeeded && takeMatch != null) {
            Confidence.HIGH
        } else {
            Confidence.LOW
        }

        return ParsedMedicine(
            name = name,
            strength = strengthText,
            form = form,
            countPerDose = countPerDose,
            timesPerDay = timesPerDay,
            suggestedTimes = suggestedTimes,
            quantity = quantity,
            asNeeded = asNeeded,
            sourceLine = line,
            confidence = confidence,
            notes = notes,
        )
    }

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

    /** Spread through waking hours; she can move them afterwards. */
    fun defaultTimes(timesPerDay: Int): List<LocalTime> = when (timesPerDay) {
        1 -> listOf(LocalTime.of(9, 0))
        2 -> listOf(LocalTime.of(9, 0), LocalTime.of(21, 0))
        3 -> listOf(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(20, 0))
        4 -> listOf(LocalTime.of(8, 0), LocalTime.of(12, 0), LocalTime.of(16, 0), LocalTime.of(20, 0))
        else -> emptyList()
    }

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
