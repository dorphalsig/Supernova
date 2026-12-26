package app.suprnova.core.graph

import app.suprnova.core.playback.LeaveAction
import app.suprnova.core.playback.Leaving

/**
 * Stops whatever plays until the task of leaving writes the rule, so that no stream keeps the connection of the account
 * while the app is not to be seen. There is no sound in the background and no floating window yet.
 */
internal fun leavingPart(graph: CoreGraph): Leaving = object : Leaving {
    override fun leave(pipAllowed: Boolean): LeaveAction {
        graph.tuner.stop()
        return LeaveAction.STOP
    }

    // The passes of the PIN end as with the real object.
    override fun hidden() = graph.gate.hidden()

    override fun windowClosed() = graph.tuner.stop()
}
