package app.suprnova.core.screens

import app.suprnova.core.common.SyncProblem
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState

/*
 * Where the button "Check login and address" shows. The player has its own table of causes, see [problemOf].
 */

/** The problems whose cause can be the login or the address. LOGIN_UNREADABLE joins with "Forgot PIN" (S41). */
private val LOGIN_PROBLEMS = setOf(SyncProblem.NO_ANSWER, SyncProblem.WRONG_LOGIN, SyncProblem.EXPIRED)

/**
 * The problem that the screen of [part] names with the button, or null. It is that of the part itself, otherwise that of the
 * channels, because the login check belongs to them and ends the round for all parts. While one of the two loads, there is
 * none. A part that waits for its next try in a running round counts as loading.
 */
fun loginProblem(status: CatalogStatus, part: CatalogPart): SyncProblem? {
    val states = listOfNotNull(status.parts[part], status.parts[CatalogPart.CHANNELS])
    if (states.any { it is PartState.Loading || it == PartState.WaitingForPlayback }) return null
    return states.filterIsInstance<PartState.Failed>().firstOrNull()?.problem?.takeIf { it in LOGIN_PROBLEMS }
}

/** Whether a line of the loading screen shows a problem that gets the button. */
fun hasLoginProblem(parts: Map<CatalogPart, PartState>): Boolean =
    parts.values.any { it is PartState.Failed && it.problem in LOGIN_PROBLEMS }
