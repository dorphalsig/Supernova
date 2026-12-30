package app.suprnova.core.screens

import android.content.Context
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.DialogNavigator

/** The names of the pages. Each is the route of its page, and its test tag is `page:` and the name. */
object Page {
    const val NOTHING = "nothing"
    const val SETUP = "setup"
    const val LOADING = "loading"
    const val HOME = "home"
    const val LIVE_TV = "live_tv"
    const val SCHEDULE = "schedule"
    const val PLAYER = "player"
    const val PIN = "pin"
    const val SETTINGS = "settings"
    const val MOVIES = "movies"
    const val MOVIE_LIST = "movie_list"
    const val MOVIE_PAGE = "movie_page"
    const val MOVIE_PLAYER = "movie_player"
}

/** The back stack as [FrameRules] changes it. A test replaces it, the apps use [NavPages]. */
interface Pages {
    /** The page on top, null before the first one. */
    val current: String?

    /** Opens [page] on top. A second call for the same page changes nothing. */
    fun open(page: String)

    /** [page] as the only page: Back leaves the app. */
    fun only(page: String)

    /** [page] directly on top of Home, the lowest page. */
    fun overHome(page: String)

    /** Returns to Home. */
    fun backToHome()

    /** Removes the page on top. */
    fun back()
}

/** [Pages] on the navigation of Compose. [controller] goes into the `NavHost` of the frame. */
class NavPages(context: Context) : Pages {
    val controller = NavHostController(context).apply {
        navigatorProvider.addNavigator(ComposeNavigator())
        navigatorProvider.addNavigator(DialogNavigator())
    }

    override val current: String? get() = controller.currentDestination?.route

    override fun open(page: String) = controller.navigate(page) { launchSingleTop = true }

    override fun only(page: String) = controller.navigate(page) { popUpTo(controller.graph.id) { inclusive = true } }

    override fun overHome(page: String) = controller.navigate(page) { popUpTo(Page.HOME) }

    override fun backToHome() {
        if (!controller.popBackStack(Page.HOME, inclusive = false)) only(Page.HOME)
    }

    override fun back() {
        controller.popBackStack()
    }
}
