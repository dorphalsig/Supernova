package app.suprnova.core.xc

import app.suprnova.core.common.MovieDetails
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private val EMPTY = MovieDetails(null, null, null, null, null, null, null, null, null)

/** Is each field read by its row of the table "Details of a movie", with each of its fallbacks? */
class MovieDetailsAnswerTest {
    private fun read(answer: String): MovieDetails = runBlocking {
        movieDetailsOf(Json.parseToJsonElement(answer).jsonObject) { address -> address.takeUnless { "unusable" in it }?.let { "marked:$it" } }
    }

    private fun info(fields: String) = read("""{"info":{$fields}}""")

    @Test
    fun everyField() {
        val answer = """{"info":{"plot":"P","description":"D","cast":"C","actors":"A","genre":"Drama, War",
            "releasedate":"1999-03-14","release_date":"2001-01-01","rating":"7.125","duration":"01:24:57","duration_secs":86,
            "movie_image":"m","cover_big":"b","backdrop_path":["x","y"],"age":"18","runtime":"5"},
            "movie_data":{"container_extension":"mkv","direct_source":"secret"}}"""
        assertEquals(MovieDetails("P", "C", "Drama, War", 1999, 7.125, 5097, "marked:m", "marked:x", "mkv"), read(answer))
    }

    @Test
    fun theSecondFieldWhereTheFirstSaysNothing() {
        for (nothing in listOf("\"\"", "\"  \"", "\"0\"", "0", "\"N/A\"", "null", "[\"list\"]", "{}", "true")) {
            val details = info(
                """"plot":$nothing,"description":"D","cast":$nothing,"actors":"A","releasedate":$nothing,"release_date":"2001-05-05",
                   "movie_image":$nothing,"cover_big":"b"""",
            )
            assertEquals(nothing, EMPTY.copy(plot = "D", cast = "A", year = 2001, picture = "marked:b"), details)
        }
    }

    @Test
    fun aFieldThatSaysNothingOrHasTheWrongTypeIsMissing() {
        for (nothing in listOf("\"\"", "\" \"", "\"0\"", "0", "\"N/A\"", "null", "{}", "true")) {
            val fields = listOf(
                "plot", "description", "cast", "actors", "genre", "releasedate", "release_date", "rating", "duration",
                "duration_secs", "movie_image", "cover_big", "backdrop_path",
            ).joinToString { "\"$it\":$nothing" }
            assertEquals(nothing, EMPTY, read("""{"info":{$fields},"movie_data":{"container_extension":$nothing}}"""))
        }
    }

    @Test
    fun theYearIsTheFirstFourDigitsOfADate() {
        assertEquals(1984, info(""""releasedate":"1984"""").year)
        assertEquals(2002, info(""""releasedate":"14.03.1999","release_date":"2002-01-01"""").year)
        assertNull(info(""""releasedate":1999""").year)
    }

    @Test
    fun theRatingAsNumberOrText() {
        assertEquals(6.0, info(""""rating":6""").rating)
        assertEquals(6.5, info(""""rating":" 6.5 """").rating)
        for (bad in listOf("\"good\"", "\"NaN\"", "0.0", "-1", "[5]")) assertNull(bad, info(""""rating":$bad""").rating)
    }

    @Test
    fun theLength() {
        assertEquals(5400, info(""""duration":"01:30:00","duration_secs":100""").seconds)
        // Without a length in duration, duration_secs counts. Below 600 it holds minutes.
        for (duration in listOf("90 min", "00:00:00", "01:75:00")) {
            assertEquals(duration, 7000, info(""""duration":"$duration","duration_secs":7000""").seconds)
        }
        assertEquals(5160, info(""""duration_secs":86""").seconds)
        assertEquals(35940, info(""""duration_secs":"599"""").seconds)
        assertEquals(600, info(""""duration_secs":600""").seconds)
        assertNull(info(""""duration_secs":-5""").seconds)
    }

    @Test
    fun thePictures() {
        assertEquals("marked:one", info(""""backdrop_path":"one"""").backdrop)
        assertEquals("marked:two", info(""""backdrop_path":["",7,"two"]""").backdrop)
        assertNull(info(""""backdrop_path":[]""").backdrop)
        // An address that must not be used gives way to the next field.
        assertEquals("marked:b", info(""""movie_image":"unusable","cover_big":"b"""").picture)
        assertNull(info(""""movie_image":"unusable"""").picture)
    }

    @Test
    fun theExtensionHasOneToFiveSmallLettersAndDigits() {
        fun extension(value: String) = read("""{"movie_data":{"container_extension":$value}}""").extension
        assertEquals("mp4", extension("\"mp4\""))
        assertEquals("m2tsx", extension("\"m2tsx\""))
        for (bad in listOf("\"MKV\"", "\"matroska\"", "\"../x\"", "\".mp4\"", "4")) assertNull(bad, extension(bad))
    }

    @Test
    fun anAnswerWithoutInfo() {
        assertEquals(EMPTY, read("""{"info":[]}"""))
        assertEquals(EMPTY, read("{}"))
        assertEquals(EMPTY, read("""{"info":"none"}"""))
        assertEquals(EMPTY.copy(extension = "avi"), read("""{"info":[],"movie_data":{"container_extension":"avi"}}"""))
    }
}
