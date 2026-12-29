package app.suprnova.core.screens

import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.Message
import app.suprnova.core.common.Quality
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.StopCause
import app.suprnova.core.playback.TitleState
import app.suprnova.core.screens.ProblemButton.BACK
import app.suprnova.core.screens.ProblemButton.BROWSE_CATALOG
import app.suprnova.core.screens.ProblemButton.CHECK_LOGIN
import app.suprnova.core.screens.ProblemButton.OTHER_LISTING
import app.suprnova.core.screens.ProblemButton.RETRY
import app.suprnova.core.screens.ProblemButton.STOP_TRYING
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.PlayableListing
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One test for each row of the tables of states and causes. */
class PlayerProblemTest {
    private val card = ChannelCard(
        TitleId(1), number = 1, name = "Arena One", logo = LogoSource(AccountId(1), null, null, "A"), quality = Quality.HD,
        category = "", isFavorite = false, isGone = false, savedEntry = null, listings = emptyList(),
    )
    private val channel = PlayableChannel(card, AccountId(1), StreamFormat.HLS, null, lockedNow = false, isRadio = false)
    private val listing = PlayableListing(ListingId(2), 2, Quality.HD, "Arena One HD")

    private fun of(state: PlayerState) = problemOf(state, "My provider", ZoneOffset.UTC)

    private fun stopped(cause: StopCause, other: PlayableListing? = null) = of(PlayerState.Stopped(channel, cause, other))!!

    private fun check(problem: PlayerProblem, title: Int, text: Int?, vararg buttons: ProblemButton) {
        assertEquals(title, problem.title.id)
        assertEquals(text, problem.text?.id)
        assertEquals(buttons.toList(), problem.buttons)
    }

    @Test fun loadingPlayingAndIdleHaveNone() {
        assertNull(of(PlayerState.Idle))
        assertNull(of(PlayerState.Loading(channel)))
        assertNull(of(PlayerState.Playing(channel, listing)))
    }

    @Test fun reconnectingNamesTheChannelAndOffersToStop() {
        val problem = of(PlayerState.Reconnecting(channel, 1))!!
        check(problem, R.string.player_interrupted_title, R.string.player_interrupted_text, STOP_TRYING)
        assertEquals(listOf("Arena One"), problem.text!!.values)
    }

    @Test fun locked() = check(of(PlayerState.Locked(channel))!!, R.string.common_locked_program, null, BACK)

    @Test fun channelNotResponding() {
        val problem = stopped(StopCause.ChannelNotResponding, listing)
        check(problem, R.string.player_not_responding_title, R.string.player_not_responding_text, RETRY, OTHER_LISTING, BACK)
        assertEquals(listOf("Arena One"), problem.title.values)
    }

    @Test fun userStoppedWithoutAnotherListing() =
        check(stopped(StopCause.UserStopped), R.string.player_not_responding_title, R.string.player_not_responding_text, RETRY, BACK)

    @Test fun allConnectionsInUseCountTheLimit() {
        val problem = stopped(StopCause.AllConnectionsInUse(2), listing)
        check(problem, R.string.player_connections_title, R.plurals.player_connections_text, RETRY, BACK)
        assertEquals(2, problem.text!!.count)
        assertEquals(listOf(2), problem.text!!.values)
    }

    @Test fun providerUnreachable() = check(
        stopped(StopCause.ProviderUnreachable), R.string.common_provider_not_answering, R.string.player_provider_down_text, RETRY, BROWSE_CATALOG, CHECK_LOGIN,
    )

    @Test fun noNetwork() =
        check(stopped(StopCause.NoNetwork), R.string.player_no_network_title, R.string.player_no_network_text, RETRY, BACK)

    @Test fun loginRefused() =
        check(stopped(StopCause.LoginRefused), R.string.common_login_refused, R.string.player_login_refused_text, RETRY, BACK, CHECK_LOGIN)

    @Test fun accountExpiredWithItsDay() {
        val problem = stopped(StopCause.AccountExpired(86_400L * 2 + 5))
        check(problem, R.string.common_account_expired, R.string.player_expired_on_text, RETRY, BROWSE_CATALOG, CHECK_LOGIN)
        assertEquals(listOf("My provider", LocalDate.of(1970, 1, 3)), problem.text!!.values)
    }

    @Test fun accountExpiredWithoutADate() {
        val problem = stopped(StopCause.AccountExpired(null))
        check(problem, R.string.common_account_expired, R.string.player_expired_text, RETRY, BROWSE_CATALOG, CHECK_LOGIN)
        assertEquals(listOf("My provider"), problem.text!!.values)
    }

    @Test fun formatNotSupported() {
        check(stopped(StopCause.FormatNotSupported, listing), R.string.player_format_title, R.string.player_format_text, OTHER_LISTING, BACK)
        check(stopped(StopCause.FormatNotSupported), R.string.player_format_title, R.string.player_format_text, BACK)
    }

    @Test fun channelGoneHasNoChannel() = check(
        of(PlayerState.Stopped(null, StopCause.ChannelGone, null))!!, R.string.player_gone_title, R.string.player_gone_text, BACK,
    )

    @Test fun loginUnreadable() =
        check(stopped(StopCause.LoginUnreadable), R.string.player_unreadable_title, R.string.player_unreadable_text, RETRY, BACK, CHECK_LOGIN)

    // Movies

    private val movie = ExampleStates.playedMovie

    private fun of(state: TitleState) = problemOf(state, "My provider", ZoneOffset.UTC)

    private fun movieStopped(cause: StopCause) = of(TitleState.Stopped(movie, cause))!!

    @Test fun aMovieThatPlaysPausesOrEndsHasNone() {
        listOf(
            TitleState.Idle, TitleState.Loading(movie), TitleState.Playing(movie, waiting = true), TitleState.Paused(movie), TitleState.Ended(movie),
        ).forEach { assertNull(of(it)) }
    }

    @Test fun aDropNamesTheMovieAndOffersToStop() {
        val problem = of(TitleState.Reconnecting(movie, 1))!!
        check(problem, R.string.player_interrupted_title, R.string.player_interrupted_text, STOP_TRYING)
        assertEquals(listOf("Paper Harbor"), problem.text!!.values)
    }

    @Test fun theTextsOfAMovieNameNoChannel() {
        for (cause in listOf(StopCause.ChannelNotResponding, StopCause.UserStopped)) {
            val problem = movieStopped(cause)
            check(problem, R.string.player_not_responding_title, R.string.movie_player_not_responding_text, RETRY, BACK)
            assertEquals(listOf("Paper Harbor"), problem.title.values)
        }
        check(movieStopped(StopCause.FormatNotSupported), R.string.movie_player_format_title, R.string.player_format_text, BACK)
        check(of(TitleState.Stopped(null, StopCause.ChannelGone))!!, R.string.movie_player_gone_title, R.string.player_gone_text, BACK)
    }

    @Test fun aMovieOffersBackInPlaceOfTheStoredCatalog() {
        check(
            movieStopped(StopCause.ProviderUnreachable), R.string.common_provider_not_answering, R.string.player_provider_down_text,
            RETRY, BACK, CHECK_LOGIN,
        )
        check(
            movieStopped(StopCause.AccountExpired(null)), R.string.common_account_expired, R.string.player_expired_text,
            RETRY, BACK, CHECK_LOGIN,
        )
        check(
            movieStopped(StopCause.LoginRefused), R.string.common_login_refused, R.string.player_login_refused_text,
            RETRY, BACK, CHECK_LOGIN,
        )
        check(movieStopped(StopCause.AllConnectionsInUse(1)), R.string.player_connections_title, R.plurals.player_connections_text, RETRY, BACK)
    }
}
