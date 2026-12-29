package app.suprnova.tablet.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.suprnova.core.R
import app.suprnova.core.screens.LocalChannelLogo
import app.suprnova.core.screens.numberText
import app.suprnova.core.storage.ChannelCard
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppIcons
import app.suprnova.tablet.frame.AppText

/** Behind the buttons and the hint. */
internal val OverPicture = Color(0xB81C1C21)

/**
 * The distances from the edges for everything over the picture. They are the same while the system bars are hidden, so that
 * nothing moves when the bars come or go.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun controlInsets(): WindowInsets = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)

/**
 * The controls of frame T5b over the picture: the way out, the channel and the buttons for the next and the previous one.
 * [card] is null while no channel is chosen.
 */
@Composable
internal fun PlayerControls(card: ChannelCard?, onBack: () -> Unit, onStep: (up: Boolean) -> Unit) {
    Box(Modifier.testTag("screen:player_info").fillMaxSize()) {
        // Dark behind the upper row, up to the edge of the screen.
        val shade = listOf(AppColors.Background.copy(alpha = 0.95f), AppColors.Background.copy(alpha = 0f))
        Box(Modifier.fillMaxWidth().height(190.dp).background(Brush.verticalGradient(shade)))
        Row(
            Modifier.windowInsetsPadding(controlInsets()).padding(start = 20.dp, top = 4.dp, end = 24.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackArrow(onBack, Modifier.testTag("back"))
            if (card != null) {
                Spacer(Modifier.width(12.dp))
                LocalChannelLogo.current.Show(card.logo, Modifier.testTag("logo").size(40.dp, 30.dp))
                Spacer(Modifier.width(16.dp))
                Row(Modifier.testTag("title").weight(1f, fill = false)) {
                    card.number?.let {
                        Text(numberText(it), Modifier.padding(end = 14.dp), style = AppText.Title, color = AppColors.Text)
                    }
                    Text(card.name, style = AppText.Title, color = AppColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // At the height of the ring, whatever the bars at the top and bottom. A bar or cutout at the side moves them inwards.
        Column(
            Modifier.align(Alignment.CenterEnd).windowInsetsPadding(controlInsets().only(WindowInsetsSides.Horizontal))
                .padding(end = 24.dp).aboveTheMiddle(),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            // The frames turn the arrow of "back" upwards and downwards.
            ChannelButton(stringResource(R.string.player_channel_up), 90f, { onStep(true) }, Modifier.testTag("channel_up"))
            ChannelButton(stringResource(R.string.player_channel_down), -90f, { onStep(false) }, Modifier.testTag("channel_down"))
        }
    }
}

/**
 * For what the frames center on the whole screen. Their screen has a status bar of 28 dp, and the table of the layout
 * measures below it, so the middle lies half of it higher.
 */
internal fun Modifier.aboveTheMiddle(): Modifier = padding(bottom = 28.dp)

/** The arrow at the upper left that leads out of the player. [modifier] carries the test tag. */
@Composable
internal fun BackArrow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.common_back)
    IconButton(onClick, modifier.size(48.dp).semantics { contentDescription = description }) {
        Icon(AppIcons.Back, contentDescription = null, Modifier.size(24.dp), tint = AppColors.Text)
    }
}

/**
 * The hint of frame T5b that explains tap and swipe. It takes no touch, so a tap on it is a tap on the picture. It lies as
 * far from the lower edge as in the frames, whatever the bars.
 */
@Composable
internal fun PlayerHint(modifier: Modifier) {
    Text(
        stringResource(R.string.player_tap_hint),
        modifier.padding(start = 24.dp, end = 24.dp, bottom = 64.dp).testTag("hint")
            .background(OverPicture, CircleShape).heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = 24.dp),
        style = AppText.Body, color = AppColors.Text, textAlign = TextAlign.Center,
    )
}

@Composable
private fun ChannelButton(description: String, turn: Float, onClick: () -> Unit, modifier: Modifier) {
    IconButton(
        onClick,
        modifier.size(56.dp).semantics { contentDescription = description },
        colors = IconButtonDefaults.iconButtonColors(containerColor = OverPicture, contentColor = AppColors.Text),
        shape = CircleShape,
    ) {
        Icon(AppIcons.Back, contentDescription = null, Modifier.size(24.dp).rotate(turn))
    }
}
