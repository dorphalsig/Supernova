package app.suprnova.tablet.movies

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.suprnova.core.common.MovieId
import app.suprnova.core.screens.MovieListViewModel
import app.suprnova.core.screens.movieListTitle
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppText

/** All movies of one row of Movies. So far only its title: the wall of posters is not built, so [onMovie] is not used. */
@Composable
fun MovieListScreen(model: MovieListViewModel, onMovie: (MovieId) -> Unit, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler { onBack() }
    Box(Modifier.testTag("screen:movie_list").fillMaxSize().padding(start = 24.dp, top = 11.dp, end = 24.dp)) {
        Text(
            movieListTitle(state), Modifier.testTag("title"), color = AppColors.Text, style = AppText.Heading,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
