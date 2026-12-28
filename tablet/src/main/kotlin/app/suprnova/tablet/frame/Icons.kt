package app.suprnova.tablet.frame

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The icons of the Figma frames that the setup uses. */
object AppIcons {
    private fun icon(name: String, size: Float, path: String): ImageVector =
        ImageVector.Builder(name, defaultWidth = size.dp, defaultHeight = size.dp, viewportWidth = size, viewportHeight = size)
            .addPath(addPathNodes(path), pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.White))
            .build()

    val Add by lazy {
        icon("add", 24f, "M11.25 12.75H5.75C5.3 12.75 5 12.4 5 12S5.3 11.25 5.75 11.25H11.25V5.75C11.25 5.3 11.6 5 12 5S12.75 5.3 12.75 5.75V11.25H18.25C18.7 11.25 19 11.6 19 12S18.7 12.75 18.25 12.75H12.75V18.25C12.75 18.7 12.4 19 12 19S11.25 18.7 11.25 18.25Z")
    }
    val Check by lazy {
        icon("check", 24f, "M9.45 15.7L18.52 6.62C18.82 6.32 19.3 6.32 19.6 6.62S19.9 7.4 19.6 7.7L9.97 17.32C9.67 17.62 9.22 17.62 8.92 17.32L4.37 12.77C4.07 12.47 4.1 12 4.4 11.7S5.17 11.4 5.47 11.7Z")
    }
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
}
