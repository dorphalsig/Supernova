package app.suprnova.core.screens

import org.junit.Assert.assertEquals
import org.junit.Test

/** Does a jump button get Material's round arrow for its number of seconds? */
class JumpIconTest {
    @Test fun aNumberedArrowForFiveTenAndThirtySeconds() {
        for (seconds in listOf(5L, 10L, 30L)) {
            assertEquals("replay_$seconds", jumpIcon(seconds, forward = false).name)
            assertEquals("forward_$seconds", jumpIcon(seconds, forward = true).name)
        }
    }

    @Test fun anArrowWithoutANumberForAnyOtherLength() {
        assertEquals("replay_plain", jumpIcon(15, forward = false).name)
        assertEquals("forward_plain", jumpIcon(15, forward = true).name)
    }
}
