package app.suprnova.fakeprovider

/** The requests a fault can be limited to. PICTURE is only hit if it is named. */
enum class Endpoint { LOGIN, CATEGORIES, LIVE, MOVIES, SERIES, SHORT_GUIDE, GUIDE, STREAM, PICTURE, DETAILS }

/** What the fake does instead of answering well. */
sealed interface Fault {
    /** An HTTP code with an empty body, such as 401, 403, 429, 500 or 511. */
    data class Status(val code: Int) : Fault

    /** The connection is taken and no answer ever begins. */
    data object Silence : Fault

    /** The answer begins and goes silent in the middle. */
    data object Stall : Fault

    /** The connection closes in the middle of the answer. */
    data object BreakOff : Fault

    /** A complete transfer of half the document. A live stream ends cleanly after one clip of 10 seconds, a movie after half of its 10 minutes. */
    data object Truncated : Fault

    /** Code 200 with a web page. */
    data object Html : Fault

    /** Code 200 with JSON of another form. */
    data object OtherJson : Fault

    /** Code 200 with `{}`. */
    data object EmptyObject : Fault

    /** Code 200 with the answer of the login check, whatever was asked. */
    data object UserInfo : Fault

    /** Code 302. Without a [target], to the same request on the second server under another host name. */
    data class Redirect(val target: String? = null) : Fault

    /** The right answer, sent slowly over [millis]. Streams are not slowed. */
    data class Slow(val millis: Long) : Fault
}

/** A fault that is switched on. [id] is a channel, category or movie, [times] the requests left to hit. */
internal class Active(val fault: Fault, val endpoints: Set<Endpoint>, val id: String?, var times: Int?) {
    fun hits(endpoint: Endpoint, requestId: String?): Boolean =
        (if (endpoints.isEmpty()) endpoint != Endpoint.PICTURE else endpoint in endpoints) &&
            (id == null || id == requestId) && times != 0

    override fun toString() =
        "$fault on ${endpoints.ifEmpty { "everything" }}" + (id?.let { " id $it" } ?: "") + (times?.let { ", $it left" } ?: "")
}
