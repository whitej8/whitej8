package com.dosed.domain

/**
 * Finds the medication list inside a clinical export, so that nothing outside it is parsed.
 *
 * This exists because of the rule in SPEC.md section 7: a clinical export also carries allergies,
 * lab panels, visit notes and discharge instructions, and a parser that sweeps a whole document
 * for a name next to a strength will invent medicines out of all of them. An allergy line reads
 * "PENICILLIN 500 MG - rash", a lab panel has units beside every number, and discharge
 * instructions quote the drugs they tell someone to stop taking. Each of those would import as a
 * medicine.
 *
 * So: locate the list, parse inside it, ignore the rest. If the list cannot be located, say so
 * rather than guessing, and let the import fall back to the bottle photo.
 *
 * Pure Kotlin on a string, so every rule here is unit-testable without a PDF or a phone.
 */
object MedicationListSection {

    /**
     * A heading that opens the medication list. The word has to be the heading, not merely in the
     * line: "Medications" and "Current Medications:" open the list, while "Medications were
     * reviewed with the patient" is a sentence in a visit note and opens nothing.
     */
    private val OPENS = Regex(
        """^\s*[-*#\s]*(?:\d+\s*[.)]\s*)?""" +
            """(?:current|active|home|discharge|outpatient|ongoing)?\s*""" +
            """(?:medications?|medicines?|meds?|prescriptions?|drugs?|rx)""" +
            """(?:\s+list|\s+record|\s+summary)?\s*[:\-–]?\s*${'$'}""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * A heading that closes it. Everything a clinical export puts next to a medication list and
     * that carries drug names, strengths or units of its own.
     */
    private val CLOSES = Regex(
        """^\s*[-*#\s]*(?:\d+\s*[.)]\s*)?(?:""" +
            "allerg(?:y|ies)|adverse\\s+reactions?|intolerances?|" +
            "immuni[sz]ations?|vaccines?|" +
            "lab(?:oratory)?\\s*(?:results?|panels?|work)?|results?|vitals?|vital\\s+signs|" +
            "problem\\s+list|diagnos[ei]s|diagnoses|assessment|plan|" +
            "visit\\s+(?:notes?|summary|information)|encounters?|appointments?|" +
            "discharge\\s+instructions?|instructions?|patient\\s+instructions?|" +
            "procedures?|surger(?:y|ies)|imaging|radiology|" +
            "(?:social|family|past\\s+medical|medical)\\s+histor(?:y|ies)|histor(?:y|ies)|" +
            "care\\s+team|providers?|insurance|billing|demographics|" +
            "notes?|comments?|follow[\\s-]?up" +
            """)\s*[:\-–]?\s*${'$'}""",
        RegexOption.IGNORE_CASE,
    )

    sealed interface Outcome {
        /** The list was found. [text] is its lines and nothing else. */
        data class Found(val text: String, val headingLine: String) : Outcome

        /**
         * No heading that opens a medication list. The caller says so and offers the bottle
         * photo: parsing the whole document instead is the failure this object exists to prevent.
         */
        data object NotFound : Outcome
    }

    fun locate(document: String): Outcome {
        val lines = document.lines()
        val start = lines.indexOfFirst { OPENS.matches(it) }
        if (start < 0) return Outcome.NotFound

        val body = mutableListOf<String>()
        for (index in (start + 1) until lines.size) {
            val line = lines[index]
            // A second medication heading does not close the list: an export may split it into
            // "Current Medications" and "Discharge Medications", and both are medications.
            if (CLOSES.matches(line) && !OPENS.matches(line)) break
            body += line
        }

        // A heading with nothing under it is not a list, and it is better to say the list could
        // not be found than to hand the parser an empty string and report no medicines.
        if (body.none { it.isNotBlank() }) return Outcome.NotFound

        return Outcome.Found(body.joinToString("\n").trim('\n'), lines[start].trim())
    }
}
