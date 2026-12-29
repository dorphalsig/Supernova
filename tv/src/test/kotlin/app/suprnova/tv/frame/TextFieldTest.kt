package app.suprnova.tv.frame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A field must hand over every letter, however slowly its owner gives the text back. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w960dp-h540dp-television-xhdpi")
class TextFieldTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val typed = "abcdefghij"
    private val field get() = compose.onNode(hasSetTextAction())

    private fun typeWithGaps(frames: Int) {
        compose.mainClock.autoAdvance = false
        typed.forEach { letter ->
            field.performTextInput(letter.toString())
            repeat(frames) { compose.mainClock.advanceTimeByFrame() }
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun noLetterIsLostWhateverTheGapBetweenThem() {
        val owner = mutableStateOf("")
        compose.setContent { AppTheme { AppTextField("Name", owner.value, { owner.value = it }) } }
        for (frames in 0..5) {
            typeWithGaps(frames)
            assertEquals("gap of $frames frames, field", typed, field.text())
            assertEquals("gap of $frames frames, owner", typed, owner.value)
            compose.runOnUiThread { owner.value = "" }
            compose.waitForIdle()
            field.assertTextEquals("")
        }
    }

    /** A view model can give a text back several letters late. */
    @Test
    fun anOwnerThatAnswersLateDoesNotTakeLettersBack() {
        val owner = mutableStateOf("")
        val notYetShown = ArrayDeque<String>()
        compose.setContent { AppTheme { AppTextField("Name", owner.value, { notYetShown += it }) } }
        compose.mainClock.autoAdvance = false
        typed.forEachIndexed { index, letter ->
            field.performTextInput(letter.toString())
            compose.mainClock.advanceTimeByFrame()
            // One answer for every second letter, so that the owner falls further behind.
            if (index % 2 == 1) compose.runOnUiThread { owner.value = notYetShown.removeFirst() }
            compose.mainClock.advanceTimeByFrame()
        }
        while (notYetShown.isNotEmpty()) {
            compose.runOnUiThread { owner.value = notYetShown.removeFirst() }
            compose.mainClock.advanceTimeByFrame()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(typed, field.text())
    }

    @Test
    fun aChangeByTheOwnerShowsAlsoAfterTyping() {
        val owner = mutableStateOf("")
        compose.setContent { AppTheme { AppTextField("Name", owner.value, { owner.value = it }) } }
        typeWithGaps(1)
        compose.runOnUiThread { owner.value = "alex" }
        compose.waitForIdle()
        field.assertTextEquals("alex")
        // A text that was typed before is a change by the owner too, once it was given back.
        compose.runOnUiThread { owner.value = "abc" }
        compose.waitForIdle()
        field.assertTextEquals("abc")
    }

    private fun SemanticsNodeInteraction.text() = fetchSemanticsNode().config[SemanticsProperties.EditableText].text
}
