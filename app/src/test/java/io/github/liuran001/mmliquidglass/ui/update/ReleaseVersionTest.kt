package io.github.liuran001.mmliquidglass.ui.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseVersionTest {
    @Test fun comparesNumericVersionsAndRevisions() {
        assertTrue(ReleaseVersion.isNewer("v0.10.0-R1", "0.9.0-R9"))
        assertTrue(ReleaseVersion.isNewer("v0.7.0-R10", "0.7.0-R2"))
        assertTrue(ReleaseVersion.isNewer("v0.7.1", "0.7.0-R99"))
        assertFalse(ReleaseVersion.isNewer("v0.7.0-R1", "0.7.0-R1"))
        assertFalse(ReleaseVersion.isNewer("v0.7.0-R1", "0.7.0-R2"))
        assertEquals(ReleaseVersion.key("v0.7.0-R1"), ReleaseVersion.key("0.7-R01"))
    }

    @Test fun promptsOncePerVersionButAllowsManualChecks() {
        val shown = setOf(ReleaseVersion.key("v0.7.1-R1"))
        assertFalse(ReleaseVersion.shouldPrompt("0.7.1-R1", "0.7.0-R1", shown, false))
        assertTrue(ReleaseVersion.shouldPrompt("0.7.1-R1", "0.7.0-R1", shown, true))
        assertTrue(ReleaseVersion.shouldPrompt("0.7.1-R2", "0.7.0-R1", shown, false))
        assertFalse(ReleaseVersion.shouldPrompt("0.7.0-R1", "0.7.0-R1", shown, true))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownVersionFormats() {
        ReleaseVersion.key("nightly")
    }
}
