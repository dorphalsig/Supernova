package app.suprnova.core.playback

import app.suprnova.core.common.DeviceType
import app.suprnova.core.common.ProfileType

/**
 * What happens to [item] when the user leaves the app (DEC-65). An ADULT profile leaves nothing behind.
 *
 * @param pipAllowed whether the device has a floating window and Android's setting for the app allows it
 */
fun onLeave(device: DeviceType, profile: ProfileType, item: LeavingItem, pipAllowed: Boolean): LeaveAction = when {
    profile == ProfileType.ADULT -> LeaveAction.STOP
    item == LeavingItem.RADIO -> LeaveAction.KEEP_SOUND
    device == DeviceType.TABLET && pipAllowed -> LeaveAction.FLOATING_WINDOW
    else -> LeaveAction.STOP
}

enum class LeavingItem { RADIO, VIDEO }

enum class LeaveAction { STOP, KEEP_SOUND, FLOATING_WINDOW }

interface Leaving {                                                         // called by the activities, on main
    fun leave(pipAllowed: Boolean): LeaveAction                             // the user leaves the app. STOP is already done
    fun hidden()                                                            // onStop, or the floating window opened: Gate.hidden()
    fun windowClosed()                                                      // the floating window was closed, or the screen went off: stops a video
}
