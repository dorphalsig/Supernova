package app.suprnova.core.screens

import app.suprnova.core.R
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState

/*
 * Where the button "Check login and address" shows. The player has its own table of causes, see [problemOf].
 */

/** The problems whose cause can be the login or the address. An unreadable login has "Forgot PIN" as the way out. */
private val LOGIN_PROBLEMS =
    setOf(SyncProblem.NO_ANSWER, SyncProblem.WRONG_LOGIN, SyncProblem.EXPIRED, SyncProblem.LOGIN_UNREADABLE)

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

/** The text of a problem in a line of the loading screen and in place of the channels or the movies. */
fun problemText(problem: SyncProblem): Int = when (problem) {
    SyncProblem.NO_ANSWER -> R.string.common_provider_not_answering
    SyncProblem.WRONG_LOGIN -> R.string.common_login_refused
    SyncProblem.EXPIRED -> R.string.common_account_expired
    SyncProblem.TOO_MANY_REQUESTS -> R.string.loading_too_many_requests
    SyncProblem.STORAGE_FULL -> R.string.loading_storage_full
    SyncProblem.LOGIN_UNREADABLE -> R.string.loading_login_unreadable
    else -> R.string.loading_part_failed
}

/** Whether a line of the loading screen shows a problem that gets the button. */
fun hasLoginProblem(parts: Map<CatalogPart, PartState>): Boolean =
    parts.values.any { it is PartState.Failed && it.problem in LOGIN_PROBLEMS }
