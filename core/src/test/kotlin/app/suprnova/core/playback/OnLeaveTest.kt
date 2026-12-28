package app.suprnova.core.playback

import app.suprnova.core.common.DeviceType
import app.suprnova.core.common.ProfileType
import org.junit.Assert.assertEquals
import org.junit.Test

/** The rule for leaving the app, with every combination of its inputs. */
class OnLeaveTest {
    /** Device, item, floating window allowed, and the answer for every profile but ADULT. */
    private val table = listOf(
        Row(DeviceType.TV, LeavingItem.RADIO, false, LeaveAction.KEEP_SOUND),
        Row(DeviceType.TV, LeavingItem.RADIO, true, LeaveAction.KEEP_SOUND),
        Row(DeviceType.TV, LeavingItem.VIDEO, false, LeaveAction.STOP),
        Row(DeviceType.TV, LeavingItem.VIDEO, true, LeaveAction.STOP),
        Row(DeviceType.TABLET, LeavingItem.RADIO, false, LeaveAction.KEEP_SOUND),
        Row(DeviceType.TABLET, LeavingItem.RADIO, true, LeaveAction.KEEP_SOUND),
        Row(DeviceType.TABLET, LeavingItem.VIDEO, false, LeaveAction.STOP),
        Row(DeviceType.TABLET, LeavingItem.VIDEO, true, LeaveAction.FLOATING_WINDOW),
    )

    private data class Row(val device: DeviceType, val item: LeavingItem, val pipAllowed: Boolean, val expected: LeaveAction)

    @Test
    fun theTableHasEveryCombination() =
        assertEquals(DeviceType.entries.size * LeavingItem.entries.size * 2, table.map { it.copy(expected = LeaveAction.STOP) }.toSet().size)

    @Test
    fun everyProfileButAdultFollowsTheTable() {
        for (profile in ProfileType.entries - ProfileType.ADULT) for (row in table) {
            assertEquals("$profile $row", row.expected, onLeave(row.device, profile, row.item, row.pipAllowed))
        }
    }

    @Test
    fun anAdultProfileAlwaysStops() {
        for (row in table) assertEquals("$row", LeaveAction.STOP, onLeave(row.device, ProfileType.ADULT, row.item, row.pipAllowed))
    }
}
