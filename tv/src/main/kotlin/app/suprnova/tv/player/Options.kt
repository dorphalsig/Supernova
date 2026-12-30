package app.suprnova.tv.player

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.screens.MoviePlayerViewModel
import app.suprnova.core.screens.OptionRow
import app.suprnova.core.screens.OptionsPart
import app.suprnova.core.screens.OptionsSection
import app.suprnova.core.screens.PlayerScreenState
import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.screens.channelCard
import app.suprnova.core.screens.channelOptions
import app.suprnova.core.screens.choose
import app.suprnova.core.screens.optionName
import app.suprnova.core.screens.optionValue
import app.suprnova.core.screens.optionsTitle
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.MenuRow
import app.suprnova.tv.frame.onKey

/** The places of the rows. The frames of a channel and of a movie differ. */
private class Spacing(val top: Dp, val belowHeading: Dp, val betweenRows: Dp, val betweenSections: Dp)

private val CHANNEL_SPACING = Spacing(top = 28.dp, belowHeading = 6.dp, betweenRows = 0.dp, betweenSections = 4.dp)
private val MOVIE_SPACING = Spacing(top = 30.dp, belowHeading = 8.dp, betweenRows = 2.dp, betweenSections = 14.dp)

/** The panel of a channel, frame 07d: Quality, Audio, Subtitles and the favorite button. */
@Composable
internal fun ChannelOptions(model: PlayerViewModel, state: PlayerScreenState) {
    val sections = channelOptions(state.player, state.stream).sortedBy { it.part != OptionsPart.QUALITY }
    val card = state.player.channelCard
    OptionsPanel(
        "player_options", sections, stringResource(R.string.player_no_options), asked = null, CHANNEL_SPACING, model::choose,
        model::closePanel,
        // The channel keys still change the channel.
        Modifier.onPreviewKeyEvent { event ->
            val code = event.key.nativeKeyCode
            val action: (() -> Unit)? = when (code) {
                KeyEvent.KEYCODE_CHANNEL_UP -> ({ model.step(true) })
                KeyEvent.KEYCODE_CHANNEL_DOWN -> ({ model.step(false) })
                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> ({ model.digit(code - KeyEvent.KEYCODE_0) })
                else -> null
            }
            if (action != null && event.type == KeyEventType.KeyDown) action()
            action != null
        },
        footer = card?.let {
            { modifier ->
                AppButton(
                    stringResource(if (it.isFavorite) R.string.common_remove_from_favorites else R.string.common_favorite),
                    model::toggleFavorite, modifier.testTag("favorite"), if (it.isFavorite) AppIcons.Favorite else AppIcons.FavoriteBorder,
                    lines = 2,
                )
            }
        },
    )
}

/** The panel of a movie, frame 12f. [asked] is the section of the button that opened it. */
@Composable
internal fun MovieOptions(model: MoviePlayerViewModel, sections: List<OptionsSection>, asked: OptionsPart, keys: Modifier) {
    OptionsPanel(
        "movie_player_options", sections, stringResource(R.string.movie_player_no_options), asked, MOVIE_SPACING, model::choose,
        model::closeOptions, keys, footer = null,
    )
}

/**
 * The panel at the right edge, beside the picture. Back and Left close it. The focus begins on the chosen row of the [asked]
 * section, or of the first one.
 */
@Composable
private fun OptionsPanel(
    screen: String, sections: List<OptionsSection>, none: String, asked: OptionsPart?, spacing: Spacing, onChoose: (OptionRow) -> Unit,
    onClose: () -> Unit, keys: Modifier, footer: (@Composable (Modifier) -> Unit)?,
) {
    val rows = (sections.firstOrNull { it.part == asked } ?: sections.firstOrNull())?.rows.orEmpty()
    val first = (rows.firstOrNull { it.chosen } ?: rows.firstOrNull())?.key
    val focus = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    // After the first key the focus stays where the user put it, although the rows of a channel can still come.
    var used by remember { mutableStateOf(false) }

    // A window of its own gets the keys, and keeps the focus in the panel.
    Popup(onDismissRequest = onClose, properties = PopupProperties(focusable = true)) {
        Box(Modifier.fillMaxSize().testTag("screen:$screen")) {
            Column(
                Modifier.align(Alignment.TopEnd).testTag("panel").width(368.dp).fillMaxHeight().background(AppColors.Background)
                    .onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown) used = true
                        false
                    }
                    .onKey(Key.DirectionLeft, onClose).then(keys)
                    .onFocusChanged { hasFocus = it.hasFocus }
                    // Without anything to choose the panel holds the focus itself, so that it gets the keys.
                    .then(if (first == null && footer == null) Modifier.focusRequester(focus).focusable() else Modifier)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 32.dp, end = 48.dp, top = spacing.top, bottom = 28.dp),
            ) {
                if (sections.isEmpty()) Text(none, Modifier.testTag("no_options"), style = AppText.Body, color = AppColors.Text)
                sections.forEachIndexed { place, section ->
                    key(section.part) {
                        if (place > 0) Spacer(Modifier.height(spacing.betweenSections))
                        Text(optionsTitle(section.part), style = AppText.Heading, color = AppColors.Text)
                        Spacer(Modifier.height(spacing.belowHeading))
                        Column(verticalArrangement = Arrangement.spacedBy(spacing.betweenRows)) {
                            section.rows.forEachIndexed { number, row ->
                                key(row.key) {
                                    MenuRow(
                                        optionName(row), selected = row.chosen, onClick = { onChoose(row) },
                                        Modifier.testTag("${section.part.name.lowercase()}_${number + 1}")
                                            .then(if (row.key == first) Modifier.focusRequester(focus) else Modifier).fillMaxWidth(),
                                        value = optionValue(row), checked = row.chosen, muted = !row.supported,
                                    )
                                }
                            }
                        }
                    }
                }
                if (footer != null) {
                    Spacer(Modifier.height(20.dp))
                    footer(if (first == null) Modifier.focusRequester(focus) else Modifier)
                }
            }
            // In here, because the rows exist only now.
            LaunchedEffect(first, sections.map { section -> section.rows.map { it.key } }) {
                if (!used || !hasFocus) focus.requestFocus()
            }
        }
    }
}
