package app.suprnova.core.common

import java.time.LocalTime
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private const val MB = 1024L * 1024L

/** Every number that a test on the TV can change. The names are those of adjustable-values.md in the build spec. */
object Tunables {
    const val CATALOG_COUNTS_DEFAULT = false
    /** The three lists of a first load. */
    const val PARALLEL_CATALOG_REQUESTS = 3
    /** One more than the lists, so that a page the user opens during the load does not stop one of them. */
    const val CATALOG_PERMITS = 4
    const val LOAD_WAITS_WHILE_PLAYING = false
    const val STORE_THREADS = 1
    const val BATCH = 1_000
    const val DELETE_GROUP = 1_000

    val CONNECT_LIMIT = 8.seconds
    val READ_LIMIT = 8.seconds
    /** Some providers build a whole list before they send its first byte. */
    val LIST_START_LIMIT = 30.seconds
    /** How far a list may be ahead of its storing while a channel plays, so that it leaves the line to the channel. */
    const val AHEAD_WHILE_PLAYING = 4 * MB
    /** From the first data to the first picture or sound. Not measured yet. */
    val START_LIMIT = 12.seconds
    val START_RETRY_WAITS = listOf(0.seconds, 1.seconds, 2.seconds)
    val WATCH_RETRY_WAITS = listOf(0.seconds, 1.seconds, 2.seconds, 3.seconds, 4.seconds, 5.seconds)
    val STEADY_AFTER = 15.seconds

    /** One jump back or forward in a movie. */
    val SEEK_STEP = 10.seconds
    /** A key that is held longer than this jumps by [SEEK_HOLD_STEP] with each repeat. */
    val SEEK_HOLD_AFTER = 2.seconds
    val SEEK_HOLD_STEP = 60.seconds
    /** The controls of the movie player hide after this time without a press. */
    val CONTROLS_TIME = 4.seconds
    /** The player jumps when no further press came for this time, so several presses are one request. */
    val SEEK_WAIT = 500.milliseconds
    /** After this pause a movie gives its connection back. */
    val PAUSE_KEEPS_STREAM = 5.minutes
    /** A movie whose stream ends cleanly, but earlier than this before its length, was cut off. */
    val END_TOLERANCE = 60.seconds
    /** The place of a movie is saved after each such time of playing. */
    val SAVE_PLACE_EVERY = 30.seconds
    /** A movie that was left before this place counts as opened by mistake. */
    val PLACE_FROM = 60.seconds

    /** Time between two log lines about dropped pictures, counted while a stream plays. */
    val SMOOTHNESS_EVERY = 60.seconds

    const val BUFFER_MAX = 100 * MB
    const val OTHER_MEMORY = 105 * MB

    const val REFUSALS_END_ROUND = 3
    const val LIST_FAILURES = 2
    val WHOLE_LIST_AGAIN = 7.days
    val CATALOG_INTERVAL = 24.hours
    val GUIDE_INTERVAL = 20.hours
    val FILES_INTERVAL = 7.days
    val SECOND_READ_AFTER = 24.hours
    val KEEP_ENDED = 1.days
    const val RESERVE_AFTER = 2
    const val SHORT_GUIDE_AFTER = 2
    val OVERLAP = 5.minutes
    val LONGEST_PROGRAM = 12.hours
    val GUIDE_SWITCH = 2.hours
    const val FILL_AGREEMENT = 0.30

    const val PAGE_CHANNELS = 30
    const val PAGE_HOURS = 3
    const val PAGE_MOVIES = 60
    /** Movies in "Continue watching". */
    const val CONTINUE_MAX = 20
    const val HOME_ROW_MAX = 20
    const val EVENTS_MAX = 50
    const val PLAIN_LIST_SHARE = 0.20
    const val STATE_CHIPS_FROM = 40

    /** The time of the evening button in a country, given as its ISO 3166-1 code. */
    fun EVENING(country: String): LocalTime = if (country == "DE" || country == "AT") LocalTime.of(20, 15) else LocalTime.of(20, 0)

    val MESSAGE_TIME = 4.seconds
    /** A size that changes again within this time is not written to the log, only the last one. */
    val LOG_SETTLE = 500.milliseconds
    val INFO_BAR_TIME = 4.seconds
    val NUMBER_ENTRY_TIME = 2.seconds
    /** The waits after wrong PIN 5, 6, 7, 8. The last one also applies to every later wrong PIN. */
    val PIN_WAITS = listOf(1.minutes, 5.minutes, 15.minutes, 30.minutes, 60.minutes)

    /** Stored details of a movie are asked again after this time. */
    val DETAILS_KEPT = 30.days

    const val PICTURE_MEMORY = 30 * MB
    const val PICTURE_DISK_SHARE = 0.02
    const val PICTURE_DISK_MIN = 10 * MB
    const val PICTURE_DISK_MAX = 250 * MB
    val PICTURE_RETRY = 7.days
    const val DARK_PLATE_SHARE = 0.50

    const val LOG_FILES = 2
    const val LOG_FILE_SIZE = 2 * MB
    const val LOW_MEMORY = 1_600 * MB
}
