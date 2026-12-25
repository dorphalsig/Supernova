package app.suprnova.core.playback

import app.suprnova.core.common.DeviceType
import app.suprnova.core.common.ProfileType

fun onLeave(device: DeviceType, profile: ProfileType, item: LeavingItem, pipAllowed: Boolean): LeaveAction = TODO("rule")

enum class LeavingItem { RADIO, VIDEO }

enum class LeaveAction { STOP, KEEP_SOUND, FLOATING_WINDOW }

interface Leaving {                                                         // called by the activities, on main
    fun leave(pipAllowed: Boolean): LeaveAction                             // the user leaves the app. STOP is already done
    fun hidden()                                                            // onStop, or the floating window opened: Gate.hidden()
    fun windowClosed()                                                      // the floating window was closed, or the screen went off: stops a video
}
