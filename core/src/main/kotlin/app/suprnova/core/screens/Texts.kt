package app.suprnova.core.screens

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.suprnova.core.R
import app.suprnova.core.common.Message
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The text of a [Message], with its values formatted for the device's language. */
@Composable
fun textOf(message: Message): String {
    val values = Array(message.values.size) { index ->
        when (val value = message.values[index]) {
            is Int -> numberText(value)
            is Long -> numberText(value)
            is Instant -> timeText(value.epochSecond)
            is LocalDate -> dayText(value)
            is String -> value
            else -> error("A Message cannot hold a ${value::class.simpleName}")
        }
    }
    val count = message.count ?: return stringResource(message.id, *values)
    return pluralStringResource(message.id, count, *values)
}

@Composable
fun numberText(value: Number): String = NumberFormat.getInstance(deviceLocale()).format(value)

@Composable
fun timeText(utcSeconds: Long): String {
    // Follows the 12 or 24 hour setting of the device.
    val format = DateFormat.getTimeFormat(LocalContext.current)
    format.timeZone = TimeZone.getDefault()
    return format.format(Date(utcSeconds * 1000))
}

/** A wait such as the one after wrong PINs, in minutes and seconds: `0:30`. */
@Composable
fun waitText(seconds: Long): String = String.format(deviceLocale(), "%d:%02d", seconds / 60, seconds % 60)

@Composable
fun dayText(day: LocalDate): String {
    // The signature has no clock to pass in, so today is read here.
    val today = LocalDate.now()
    return when (day) {
        today -> stringResource(R.string.common_today)
        today.plusDays(1) -> stringResource(R.string.common_tomorrow)
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(deviceLocale()).format(day)
    }
}

@Composable
private fun deviceLocale(): Locale = LocalConfiguration.current.locales[0]
