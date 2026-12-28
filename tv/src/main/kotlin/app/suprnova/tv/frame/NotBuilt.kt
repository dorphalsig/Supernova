package app.suprnova.tv.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Text
import app.suprnova.core.R

/** The stand-in for a screen that a later story writes. */
@Composable
internal fun NotBuilt() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.common_not_built), style = AppText.Body, color = AppColors.SecondText)
    }
}
