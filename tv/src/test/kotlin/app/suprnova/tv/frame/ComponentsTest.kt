package app.suprnova.tv.frame

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.screens.Page
import app.suprnova.core.R
import app.suprnova.core.common.Message
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The shared parts: size as in the frames, reached and left with the direction keys, no text in the code. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class ComponentsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val digits = mutableListOf<Int>()
    private var deleted = 0
    private var username by mutableStateOf("")
    private var password by mutableStateOf("")

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            AppTheme { Box(Modifier.fillMaxSize().background(AppColors.Background)) { content() } }
        }
        compose.waitForIdle()
    }

    private fun node(tag: String) = compose.onNodeWithTag(tag)

    /** The node with the focus, or the one around it: a field has its tag outside of its editable part. */
    private fun assertFocus(tag: String) {
        compose.onNode(isFocused() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).assertExists("Focus is not on $tag, but on ${focusedTags()}")
    }

    private fun focusedTags() = compose.onAllNodes(isFocused()).fetchSemanticsNodes().map {
        "${it.config.getOrNull(SemanticsProperties.TestTag)} ${it.config.getOrNull(SemanticsProperties.Text)} ${it.boundsInRoot}"
    }

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun size(tag: String) = node(tag).getUnclippedBoundsInRoot().let { (it.right - it.left).value to (it.bottom - it.top).value }

    @Composable
    private fun Form() {
        Column(Modifier.padding(48.dp).width(400.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            AppTextField("Username", username, { username = it }, Modifier.testTag("username"))
            AppTextField("Password", password, { password = it }, Modifier.testTag("password"), password = true)
            AppButton("Continue", {}, Modifier.testTag("continue"), AppIcons.Check)
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Chip("Now", true, {}, Modifier.testTag("button_now"))
                Chip("Today", false, {}, Modifier.testTag("button_day"))
            }
            ListRow("Schedule", {}, Modifier.testTag("row_1").width(264.dp))
            ListRow("Quality", {}, Modifier.testTag("row_2").width(264.dp), value = "HD")
        }
    }

    @Test
    fun componentsHaveTheSizesOfTheFrames() {
        show { Form() }
        assertEquals(40f, size("continue").second, 0.5f)
        assertEquals(113f, size("continue").first, 3f)
        assertEquals(36f, size("button_now").second, 0.5f)
        assertEquals(61f, size("button_now").first, 3f)
        assertEquals(48f, size("row_1").second, 0.5f)
        assertEquals(70f, size("username").second, 1f)
    }

    @Test
    fun theDirectionKeysReachAndLeaveEveryComponent() {
        show { Form() }
        compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("username"))).requestFocus()
        assertFocus("username")
        press(Key.DirectionDown); assertFocus("password")
        press(Key.DirectionDown); assertFocus("continue")
        // The button is wider than one chip, so Down from it can land on either.
        press(Key.DirectionDown); press(Key.DirectionLeft); assertFocus("button_now")
        press(Key.DirectionRight); assertFocus("button_day")
        press(Key.DirectionLeft); assertFocus("button_now")
        press(Key.DirectionDown); assertFocus("row_1")
        press(Key.DirectionDown); assertFocus("row_2")
        press(Key.DirectionUp); assertFocus("row_1")
        // A row or a button is wider than one chip, so Up from it can land on either too.
        press(Key.DirectionUp); press(Key.DirectionLeft); assertFocus("button_now")
        press(Key.DirectionUp); assertFocus("continue")
        press(Key.DirectionUp); assertFocus("password")
        press(Key.DirectionUp); assertFocus("username")
    }

    @Test
    fun aFieldHandsOverItsTextAndTakesTheOwnersText() {
        show { Form() }
        val field = compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("username")))
        field.performTextInput("sam")
        compose.waitForIdle()
        assertEquals("sam", username)
        compose.runOnUiThread { username = "alex" }
        compose.waitForIdle()
        field.assertTextEquals("alex")
    }

    @Test
    fun thePasswordShowsAsDots() {
        password = "secret"
        show { Form() }
        // The field draws dots. Its semantics keep the text and say that it is a password, so that a screen reader hides it.
        compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("password")))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
    }

    @Composable
    private fun Pin(entered: Int, extra: PadKey?) {
        PinBoxes(entered, Modifier.offset(108.dp, 362.dp))
        NumberPad({ digits += it }, { deleted++ }, Modifier.offset(568.dp, 120.dp), extra)
    }

    @Test
    fun theNumberPadStandsAsInTheFrame() {
        show { Pin(2, PadKey("Cancel", "key_cancel") {}) }
        val boxes = node("digit_1").getUnclippedBoundsInRoot()
        assertEquals(108f, boxes.left.value)
        assertEquals(56f to 64f, size("digit_4"))
        val one = node("key_1").getUnclippedBoundsInRoot()
        assertEquals(568f to 120f, one.left.value to one.top.value)
        assertEquals(88f to 68f, size("key_delete"))
        node("key_1").assertIsFocused()
    }

    @Test
    fun theDirectionKeysReachEveryKeyOfThePad() {
        show { Pin(0, PadKey("Cancel", "key_cancel") {}) }
        press(Key.DirectionRight); assertFocus("key_2")
        press(Key.DirectionRight); assertFocus("key_3")
        press(Key.DirectionDown); assertFocus("key_6")
        press(Key.DirectionDown); assertFocus("key_9")
        press(Key.DirectionDown); assertFocus("key_delete")
        press(Key.DirectionLeft); assertFocus("key_0")
        press(Key.DirectionLeft); assertFocus("key_cancel")
        press(Key.DirectionUp); assertFocus("key_7")
        press(Key.DirectionUp); assertFocus("key_4")
        press(Key.DirectionRight); assertFocus("key_5")
        press(Key.DirectionRight); press(Key.DirectionDown); press(Key.DirectionLeft); assertFocus("key_8")
    }

    @Test
    fun theNumberKeysOfTheRemoteWork() {
        show { Pin(0, null) }
        press(Key.Seven)
        press(Key.NumPad0)
        press(Key.Backspace)
        press(Key.DirectionCenter)
        assertEquals(listOf(7, 0, 1), digits)
        assertEquals(1, deleted)
        node("key_cancel").assertDoesNotExist()
    }

    @Test
    fun theShortMessageStandsAtTheBottomAndTakesNoFocus() {
        show {
            AppButton("Continue", {}, Modifier.padding(48.dp).testTag("continue"))
            ShortMessage(Message(R.string.common_loading))
        }
        node("continue").requestFocus()
        press(Key.DirectionDown)
        assertFocus("continue")
        node("message").assertIsDisplayed()
        assertTrue(node("message").getUnclippedBoundsInRoot().top.value > 450f)
    }

    /** `en-XA` puts brackets around every text of the app. A text in the code stays as it is. */
    @Test
    @Config(qualifiers = "en-rXA-w960dp-h540dp-television-xhdpi")
    fun noPlainEnglishTextIsLeft() {
        show {
            ShowMenuRail()
            NumberPad({}, {})
            PinBoxes(0, Modifier.offset(100.dp, 100.dp))
            ShortMessage(Message(R.string.common_loading))
            MainMenu(MenuRail(), open = true, withSettings = true, page = Page.LIVE_TV, {}, {}, {}, {}, {})
        }
        val texts = compose.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap {
            it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } +
                it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }
        val plain = texts.filter { text -> text.any(Char::isLetter) && !text.startsWith("[") }
        assertTrue("No texts found", texts.size > 3)
        assertEquals(emptyList<String>(), plain)
    }

    /** Pictures of the parts at the size of the frames, for the comparison by eye. They are in `tv/build/pictures`. */
    @Test
    fun picturesForTheComparison() {
        var page by mutableStateOf(0)
        show {
            when (page) {
                0 -> Form()
                1 -> Pin(2, PadKey("Cancel", "key_cancel") {})
                2 -> MainMenu(MenuRail(), open = true, withSettings = true, page = Page.LIVE_TV, {}, {}, {}, {}, {})
                else -> {
                    ShowMenuRail()
                    MainMenu(LocalMenuRail.current, open = false, withSettings = true, page = Page.LIVE_TV, {}, {}, {}, {}, {})
                    ShortMessage(Message(R.string.live_still_loading))
                }
            }
        }
        val folder = File("build/pictures").apply { mkdirs() }
        listOf("controls", "pin", "menu-open", "menu-closed").forEachIndexed { index, name ->
            compose.runOnUiThread { page = index }
            compose.waitForIdle()
            val picture = compose.onRoot().captureToImage().asAndroidBitmap()
            File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
