package com.pillcheck.vision

import android.graphics.Bitmap
import android.os.Build

/**
 * Phase 4: an on-device LLM second opinion, asked **only** on Mismatch or Can't tell, and only
 * while she is in the app looking at the result.
 *
 * Nothing leaves the phone either way: the ML Kit GenAI Prompt API runs Gemini Nano locally on
 * the handful of phones that ship it (Pixel 10, Galaxy S26 and a few others), and it is a
 * foreground-only beta API -- which fits, because the only moment it is consulted is while she
 * is on the Result screen.
 *
 * The adapter is left unimplemented on purpose. The Prompt API is beta, its artifact coordinates
 * and its feature-availability call have moved more than once, and guessing at them would
 * produce code that compiles against nothing real. [GeminiNanoSecondOpinion] documents exactly
 * what to fill in; until then [SecondOpinion.unavailable] is used and the result screen simply
 * never shows a second opinion. No other behaviour depends on it.
 */
interface SecondOpinion {

    suspend fun isAvailable(): Boolean

    data class Review(
        /** Free text to show under the result. Never replaces the local verdict. */
        val comment: String,
        /** True if the model agrees the pills do not match. */
        val agreesWithMismatch: Boolean?,
    )

    /**
     * @param photo the dose photo, already downscaled
     * @param expectedDescription e.g. "2 x white round 500 mg, 1 x yellow oval"
     * @param observedDescription what the local pipeline concluded
     */
    suspend fun review(
        photo: Bitmap,
        expectedDescription: String,
        observedDescription: String,
    ): Review?

    companion object {
        val unavailable: SecondOpinion = object : SecondOpinion {
            override suspend fun isAvailable() = false
            override suspend fun review(
                photo: Bitmap,
                expectedDescription: String,
                observedDescription: String,
            ): Review? = null
        }
    }
}

/**
 * Device gate for the Prompt API, kept separate so the rest of the app can ask "is this phone in
 * the Gemini Nano tier?" without touching the beta API.
 *
 * To finish this:
 *  1. add the ML Kit GenAI Prompt API dependency to `app/build.gradle.kts`
 *  2. in [isAvailable], call its feature-availability check and download the feature if needed
 *  3. in [review], send the bitmap plus the two descriptions and map the reply onto [Review]
 *
 * Keep the single call site in [VerificationPipeline] -- Mismatch and Can't tell only.
 */
class GeminiNanoSecondOpinion : SecondOpinion {

    override suspend fun isAvailable(): Boolean = false

    override suspend fun review(
        photo: Bitmap,
        expectedDescription: String,
        observedDescription: String,
    ): SecondOpinion.Review? = null

    companion object {
        /**
         * Rough tier check used only to decide whether to show the setting at all. Phones
         * outside this list never see the toggle.
         */
        fun looksLikeSupportedDevice(): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
            val model = "${Build.MANUFACTURER} ${Build.MODEL}".lowercase()
            return SUPPORTED_HINTS.any { model.contains(it) }
        }

        private val SUPPORTED_HINTS = listOf("pixel 10", "pixel 9", "sm-s95", "sm-s96")
    }
}
