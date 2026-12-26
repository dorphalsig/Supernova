package app.suprnova.tv.setup

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The icons of the setup and loading frames that the frame of the app does not have. */
internal object SetupIcons {
    private fun icon(name: String, size: Float, path: String): ImageVector =
        ImageVector.Builder(name, defaultWidth = size.dp, defaultHeight = size.dp, viewportWidth = size, viewportHeight = size)
            .addPath(addPathNodes(path), pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.White))
            .build()

    val Warning by lazy {
        icon("warning", 40f, "M3.8 35C2.8 35 2.3 33.9 2.75 33.1L18.9 5.2C19.4 4.4 20.6 4.4 21.1 5.2L37.25 33.1C37.7 33.9 37.2 35 36.2 35Z" +
            "M18.75 17.4V24.3C18.75 25.9 21.25 25.9 21.25 24.3V17.4C21.25 15.8 18.75 15.8 18.75 17.4Z" +
            "M18.75 28.9a1.25 1.25 0 1 0 2.5 0a1.25 1.25 0 1 0 -2.5 0Z")
    }
    val Delete by lazy {
        icon("delete", 20f, "M5.44 17.5C4.75 17.5 4.19 16.94 4.19 16.25V4.38H3.96C3.13 4.38 3.13 3.13 3.96 3.13H7.25C7.25 2.78 7.52 2.5 7.88 2.5" +
            "H12.13C12.48 2.5 12.75 2.78 12.75 3.13H16.04C16.87 3.13 16.87 4.38 16.04 4.38H15.81V16.25C15.81 16.94 15.25 17.5 14.56 17.5Z" +
            "M8.9 13.8V6.8C8.9 5.95 7.65 5.95 7.65 6.8V13.8C7.65 14.65 8.9 14.65 8.9 13.8Z" +
            "M12.35 13.8V6.8C12.35 5.95 11.1 5.95 11.1 6.8V13.8C11.1 14.65 12.35 14.65 12.35 13.8Z")
    }
    val Live by lazy {
        icon("live", 22f, "M3.2 17.42C2.45 17.42 1.83 16.8 1.83 16.04V4.13C1.83 3.36 2.45 2.75 3.2 2.75H18.8C19.55 2.75 20.17 3.36 20.17 4.13" +
            "V16.04C20.17 16.8 19.55 17.42 18.8 17.42H14.44V18.56C14.44 18.96 14.13 19.25 13.75 19.25H8.25C7.86 19.25 7.56 18.96 7.56 18.56V17.42Z" +
            "M9.83 13.31L13.98 10.66C14.4 10.38 14.4 9.79 13.98 9.51L9.83 6.85C9.4 6.6 8.78 6.83 8.78 7.45V12.72C8.78 13.34 9.4 13.6 9.83 13.31Z")
    }
}
