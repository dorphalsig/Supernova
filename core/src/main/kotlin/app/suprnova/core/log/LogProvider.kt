package app.suprnova.core.log

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.TitleId
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import org.slf4j.ILoggerFactory
import org.slf4j.IMarkerFactory
import org.slf4j.Logger
import org.slf4j.Marker
import org.slf4j.event.Level
import org.slf4j.event.LoggingEvent
import org.slf4j.helpers.AbstractLogger
import org.slf4j.helpers.BasicMarkerFactory
import org.slf4j.helpers.MessageFormatter
import org.slf4j.helpers.NOPMDCAdapter
import org.slf4j.spi.LoggingEventAware
import org.slf4j.spi.MDCAdapter
import org.slf4j.spi.SLF4JServiceProvider

/**
 * The app's own back end of SLF4J. SLF4J finds it through META-INF/services. Every message passes [PartLogger], which
 * lets no value through that could hold a private text (DEC-36).
 */
class LogProvider : SLF4JServiceProvider {
    private val loggers = ConcurrentHashMap<String, Logger>()
    private val markers = BasicMarkerFactory()
    private val mdc = NOPMDCAdapter()

    override fun getLoggerFactory() = ILoggerFactory { name -> loggers.getOrPut(name) { PartLogger(name) } }
    override fun getMarkerFactory(): IMarkerFactory = markers
    override fun getMDCAdapter(): MDCAdapter = mdc
    override fun getRequestedApiVersion() = "2.0.99"
    override fun initialize() = Unit
}

private const val PLACES = 5
private val DECODER_NAME = Regex("[A-Za-z0-9._-]{1,100}")

/** The name of a decoder of the device, such as c2.qti.avc.decoder. The one text that the log writes (DEC-36). */
internal class DecoderName(val name: String)

/** The logger of one part. LoggingEventAware: without it, SLF4J would glue the pairs of the fluent API into the text. */
private class PartLogger(part: String) : AbstractLogger(), LoggingEventAware {
    init {
        name = part
    }

    override fun handleNormalizedLoggingCall(level: Level, marker: Marker?, text: String?, values: Array<out Any?>?, error: Throwable?) =
        write(level, text, values, error)

    // Markers and key-value pairs are not written.
    override fun log(event: LoggingEvent) {
        var values: Array<out Any?>? = event.argumentArray
        var error = event.throwable
        if (error == null) MessageFormatter.getThrowableCandidate(values)?.let {
            error = it
            values = MessageFormatter.trimmedCopy(values)
        }
        write(event.level, event.message, values, error)
    }

    private fun write(level: Level, text: String?, values: Array<out Any?>?, error: Throwable?) {
        val safe = values?.map(::clean)?.toTypedArray()
        val line = buildString {
            append(Instant.now().truncatedTo(ChronoUnit.MILLIS)).append(' ').append(level).append(' ').append(name).append(' ')
            append(MessageFormatter.basicArrayFormat(text.orEmpty(), safe))
            if (error != null) appendPlaces(error)
        }
        if ("://" !in line) LogOutput.write(level, line)
    }

    private fun clean(value: Any?): Any? = when (value) {
        null, is Number, is Boolean, is AccountId, is TitleId, is ListingId, is ServerNumber -> value
        // Android's name of a decoder. A text of another shape is removed like any other.
        is DecoderName -> if (DECODER_NAME.matches(value.name)) value.name else "[String removed]"
        // The name, because an enum can override toString.
        is Enum<*> -> value.name
        else -> "[String removed]"
    }

    /** The class and the first places of an error and of its causes. Never a message. */
    private fun StringBuilder.appendPlaces(error: Throwable) {
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var next: Throwable? = error
        while (next != null && seen.add(next)) {
            append(if (seen.size == 1) "\n  error " else "\n  caused by ").append(next.javaClass.name)
            next.stackTrace.take(PLACES).forEach { append("\n    at ").append(it) }
            next = next.cause
        }
    }

    override fun getFullyQualifiedCallerName(): String? = null

    override fun isTraceEnabled() = false
    override fun isDebugEnabled() = LogOutput.debug
    override fun isInfoEnabled() = true
    override fun isWarnEnabled() = true
    override fun isErrorEnabled() = true
    override fun isTraceEnabled(marker: Marker?) = isTraceEnabled
    override fun isDebugEnabled(marker: Marker?) = isDebugEnabled
    override fun isInfoEnabled(marker: Marker?) = isInfoEnabled
    override fun isWarnEnabled(marker: Marker?) = isWarnEnabled
    override fun isErrorEnabled(marker: Marker?) = isErrorEnabled
}
