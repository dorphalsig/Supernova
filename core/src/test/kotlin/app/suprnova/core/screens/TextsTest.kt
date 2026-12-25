package app.suprnova.core.screens

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.Message
import app.suprnova.core.test.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Does a message show as a text of the device's language, with its plural, number, time and date? */
@RunWith(AndroidJUnit4::class)
class TextsTest {
    @get:Rule val compose = createComposeRule()

    private val time = Instant.parse("2026-03-05T18:30:00Z")
    private val date = LocalDate.of(2026, 3, 5)
    private lateinit var zone: TimeZone

    @Before fun useUtc() {
        zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.UTC))
    }

    @After fun restoreZone() = TimeZone.setDefault(zone)

    private fun shown(): List<String> {
        var texts = emptyList<String>()
        compose.setContent {
            texts = listOf(
                textOf(Message(R.plurals.test_channels, listOf(1), count = 1)),
                textOf(Message(R.plurals.test_channels, listOf(12_345), count = 12_345)),
                textOf(Message(R.string.test_values, listOf(1_234_567L, time, date))),
                dayText(LocalDate.now()),
                dayText(LocalDate.now().plusDays(1)),
            )
        }
        compose.waitForIdle()
        return texts
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun english() = assertEquals(
        listOf("1 channel", "12,345 channels", "1,234,567, 6:30 PM, Mar 5, 2026", "Today", "Tomorrow"),
        shown().map { it.replace('\u202f', ' ') },
    )

    @Test
    @Config(qualifiers = "de-rDE")
    fun german() = assertEquals(
        // No German texts of the app yet, so today and tomorrow stay English.
        listOf("1 Sender", "12.345 Sender insgesamt", "1.234.567; 18:30; 05.03.2026", "Today", "Tomorrow"),
        shown(),
    )
}
