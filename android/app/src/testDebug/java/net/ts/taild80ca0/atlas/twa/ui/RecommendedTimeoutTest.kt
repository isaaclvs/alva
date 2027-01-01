package net.ts.taild80ca0.atlas.twa.ui

import androidx.compose.ui.platform.AccessibilityManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendedTimeoutTest {
    /** A system that asks for [factor] times the time, and remembers what it was asked about. */
    private class Slow(val factor: Long) : AccessibilityManager {
        var asked: List<Boolean>? = null
        override fun calculateRecommendedTimeoutMillis(
            originalTimeoutMillis: Long, containsIcons: Boolean, containsText: Boolean, containsControls: Boolean,
        ): Long {
            asked = listOf(containsIcons, containsText, containsControls)
            return originalTimeoutMillis * factor
        }
    }

    @Test fun withoutAccessibilitySettingsTheUndoToastKeepsItsFiveSeconds() {
        assertEquals(5_000L, recommendedTimeoutMillis(null, UNDO_TOAST_MILLIS))
    }

    @Test fun theSystemsLongerTimeoutWinsForTheUndoToast() {
        val manager = Slow(factor = 6)
        assertEquals(30_000L, recommendedTimeoutMillis(manager, UNDO_TOAST_MILLIS))
    }

    @Test fun theToastIsAskedAboutAsTextWithAControl() {
        // "Desfazer" is a control, so the system's time to act applies and not only its time to read.
        val manager = Slow(factor = 2)
        recommendedTimeoutMillis(manager, UNDO_TOAST_MILLIS)
        assertEquals(listOf(false, true, true), manager.asked)
    }

    @Test fun theFailureAndAddMessagesFollowTheSameRule() {
        assertTrue(recommendedTimeoutMillis(Slow(3), FEEDBACK_MILLIS) > FEEDBACK_MILLIS)
        assertTrue(recommendedTimeoutMillis(Slow(3), AddScreenState.FEEDBACK_MILLIS) > AddScreenState.FEEDBACK_MILLIS)
    }
}
