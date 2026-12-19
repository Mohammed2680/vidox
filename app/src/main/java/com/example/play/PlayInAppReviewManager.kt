package com.example.play

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import com.google.android.play.core.review.ReviewManager
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Reusable Google Play In-App Review manager using the official Play Review API.
 * Strictly avoids custom/fake rating prompts and never claims a review was submitted.
 * Uses [context.packageName] dynamically so it stays compatible with any application ID
 * (including com.vidox.android).
 */
class PlayInAppReviewManager(
    context: Context,
    private val reviewManager: ReviewManager = ReviewManagerFactory.create(context.applicationContext),
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val minSuccessfulActions: Int = DEFAULT_MIN_SUCCESSFUL_ACTIONS,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS
) {
    private val appPackageName: String = context.applicationContext.packageName

    /**
     * Records a successful positive user action (e.g., completed media download or saved WhatsApp status).
     * Returns true when the app is eligible to request the official Play review flow.
     */
    fun recordSuccessfulActionAndCheckEligibility(): Boolean {
        val nextCount = prefs.getInt(KEY_SUCCESS_COUNT, 0) + 1
        prefs.edit().putInt(KEY_SUCCESS_COUNT, nextCount).apply()
        return isEligibleForReview(nextCount)
    }

    fun isEligibleForReview(currentSuccessCount: Int = prefs.getInt(KEY_SUCCESS_COUNT, 0)): Boolean {
        if (currentSuccessCount < minSuccessfulActions) return false
        val lastRequestMs = prefs.getLong(KEY_LAST_REQUEST_MS, 0L)
        if (lastRequestMs <= 0L) return true
        return (clockMs() - lastRequestMs) >= cooldownMs
    }

    fun getRecordedSuccessCount(): Int = prefs.getInt(KEY_SUCCESS_COUNT, 0)

    /**
     * Requests and launches the official Google Play In-App Review flow if eligible.
     * Note: Google Play controls whether the review dialog is actually displayed and does not
     * expose whether the user submitted a rating. Errors and unavailable Play services are
     * handled silently without interrupting the user.
     */
    fun requestReviewIfEligible(
        activity: Activity,
        onFlowFinished: () -> Unit = {}
    ) {
        if (appPackageName.isBlank() || activity.isFinishing || activity.isDestroyed) {
            onFlowFinished()
            return
        }
        if (!isEligibleForReview()) {
            onFlowFinished()
            return
        }

        // Persist timestamp before launching to prevent repeated calls during the same session
        markReviewRequested()

        try {
            reviewManager.requestReviewFlow()
                .addOnSuccessListener { reviewInfo ->
                    if (activity.isFinishing || activity.isDestroyed) {
                        onFlowFinished()
                        return@addOnSuccessListener
                    }
                    try {
                        reviewManager.launchReviewFlow(activity, reviewInfo)
                            .addOnCompleteListener { onFlowFinished() }
                    } catch (_: Exception) {
                        onFlowFinished()
                    }
                }
                .addOnFailureListener {
                    // Play Store unavailable or offline — fail silently with zero disruption
                    onFlowFinished()
                }
        } catch (_: Exception) {
            onFlowFinished()
        }
    }

    private fun markReviewRequested() {
        prefs.edit().putLong(KEY_LAST_REQUEST_MS, clockMs()).apply()
    }

    companion object {
        private const val PREFS_NAME = "vidox_play_review_prefs"
        private const val KEY_SUCCESS_COUNT = "successful_actions_count"
        private const val KEY_LAST_REQUEST_MS = "last_review_request_ms"
        const val DEFAULT_MIN_SUCCESSFUL_ACTIONS = 5
        const val DEFAULT_COOLDOWN_MS = 14L * 24L * 60L * 60L * 1000L // 14 days
    }
}
