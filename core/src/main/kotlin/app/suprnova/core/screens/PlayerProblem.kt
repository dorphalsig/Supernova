package app.suprnova.core.screens

import app.suprnova.core.R
import app.suprnova.core.common.Message
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.StopCause
import java.time.Instant
import java.time.ZoneId

/** The buttons of a problem of the player, in the order in which they show. */
enum class ProblemButton { STOP_TRYING, RETRY, OTHER_LISTING, BROWSE_CATALOG, BACK, CHECK_LOGIN }

/** What the player shows instead of the picture. [text] is null where the title says all. */
data class PlayerProblem(val title: Message, val text: Message?, val buttons: List<ProblemButton>)

/**
 * The texts and buttons of [player], by the tables of states and causes in the build spec. Null while there is no problem.
 * The button for another listing takes its quality from [PlayerState.Stopped.otherListing].
 * [ProblemButton.CHECK_LOGIN] shows only with the feature SETTINGS, which is up to the screen.
 *
 * @param accountName the name of the account, for the text of an expired account
 * @param zone the time zone of the device, for the day on which the account ended
 */
fun problemOf(player: PlayerState, accountName: String, zone: ZoneId = ZoneId.systemDefault()): PlayerProblem? = when (player) {
    PlayerState.Idle, is PlayerState.Loading, is PlayerState.Playing -> null
    is PlayerState.Reconnecting -> PlayerProblem(
        Message(R.string.player_interrupted_title),
        Message(R.string.player_interrupted_text, listOf(player.channel.card.name)),
        listOf(ProblemButton.STOP_TRYING),
    )
    is PlayerState.Locked -> PlayerProblem(Message(R.string.common_locked_program), null, listOf(ProblemButton.BACK))
    is PlayerState.Stopped -> stopped(player, accountName, zone)
}

private fun stopped(player: PlayerState.Stopped, accountName: String, zone: ZoneId): PlayerProblem {
    val retry = ProblemButton.RETRY
    val back = ProblemButton.BACK
    val browse = ProblemButton.BROWSE_CATALOG
    val check = ProblemButton.CHECK_LOGIN
    val other = listOfNotNull(ProblemButton.OTHER_LISTING.takeIf { player.otherListing != null })
    return when (val cause = player.cause) {
        StopCause.ChannelNotResponding, StopCause.UserStopped -> PlayerProblem(
            // Only ChannelGone comes without a channel.
            Message(R.string.player_not_responding_title, listOf(player.channel?.card?.name.orEmpty())),
            Message(R.string.player_not_responding_text),
            listOf(retry) + other + back,
        )
        is StopCause.AllConnectionsInUse -> PlayerProblem(
            Message(R.string.player_connections_title),
            Message(R.plurals.player_connections_text, listOf(cause.limit), count = cause.limit),
            listOf(retry, back),
        )
        StopCause.ProviderUnreachable ->
            problem(R.string.common_provider_not_answering, R.string.player_provider_down_text, retry, browse, check)
        StopCause.NoNetwork -> problem(R.string.player_no_network_title, R.string.player_no_network_text, retry, back)
        StopCause.LoginRefused -> problem(R.string.common_login_refused, R.string.player_login_refused_text, retry, back, check)
        is StopCause.AccountExpired -> PlayerProblem(
            Message(R.string.common_account_expired),
            cause.expiresAt?.let {
                val day = Instant.ofEpochSecond(it).atZone(zone).toLocalDate()
                Message(R.string.player_expired_on_text, listOf(accountName, day))
            } ?: Message(R.string.player_expired_text, listOf(accountName)),
            listOf(retry, browse, check),
        )
        StopCause.FormatNotSupported -> PlayerProblem(
            Message(R.string.player_format_title), Message(R.string.player_format_text), other + back,
        )
        StopCause.ChannelGone -> problem(R.string.player_gone_title, R.string.player_gone_text, back)
        StopCause.LoginUnreadable -> problem(R.string.player_unreadable_title, R.string.player_unreadable_text, retry, back)
    }
}

private fun problem(title: Int, text: Int, vararg buttons: ProblemButton) = PlayerProblem(Message(title), Message(text), buttons.toList())
