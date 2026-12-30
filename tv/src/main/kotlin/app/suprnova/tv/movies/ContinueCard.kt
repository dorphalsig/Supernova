package app.suprnova.tv.movies

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.screens.LocalBackdrop
import app.suprnova.core.screens.LocalPoster
import app.suprnova.core.screens.lengthLeft
import app.suprnova.core.screens.placeShare
import app.suprnova.core.storage.MovieInProgress
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppText

internal val WideWidth = 196.dp
private val WIDE_HEIGHT = 110.dp

/** The width of a poster that is as high as the wide picture. */
private val POSTER_IN_WIDE = WIDE_HEIGHT * 2 / 3

/**
 * The wide card of "Continue watching": the picture with the bar of the place, the title and the time that is left. Without a
 * backdrop the whole poster stands in the middle, and without any picture the title stands on the plain area.
 */
@Composable
internal fun ContinueCard(movie: MovieInProgress, focused: Boolean) {
    Column {
        val shape = RoundedCornerShape(8.dp)
        Box(Modifier.size(WideWidth, WIDE_HEIGHT).clip(shape).background(AppColors.High)) {
            val backdrop = movie.backdrop
            val poster = movie.card.poster
            when {
                backdrop != null -> LocalBackdrop.current.Show(backdrop, Modifier.fillMaxSize())
                poster.address != null ->
                    LocalPoster.current.Show(poster, Modifier.align(Alignment.Center).size(POSTER_IN_WIDE, WIDE_HEIGHT))
                else -> LocalPoster.current.Show(poster, Modifier.fillMaxSize())
            }
            placeShare(movie.place)?.let { share ->
                Box(
                    Modifier.align(Alignment.BottomStart).padding(8.dp).fillMaxWidth().height(4.dp)
                        .clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f)),
                ) {
                    Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(AppColors.Accent))
                }
            }
            if (focused) Box(Modifier.matchParentSize().border(3.dp, AppColors.Focus, shape))
        }
        Text(
            movie.card.name.title, Modifier.padding(top = 7.dp), color = AppColors.Text,
            style = AppText.Row.copy(lineHeight = 20.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        // Without a length the line stays empty, so that all cards are as high.
        Text(
            lengthLeft(movie.place)?.let { stringResource(R.string.common_time_left, it) }.orEmpty(),
            Modifier.padding(top = 1.dp).heightIn(min = 20.dp), color = AppColors.SecondText, style = AppText.Small,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
