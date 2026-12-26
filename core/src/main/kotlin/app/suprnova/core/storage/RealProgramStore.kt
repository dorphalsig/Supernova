package app.suprnova.core.storage

import androidx.room3.withReadTransaction
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.Sport
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Tunables
import app.suprnova.core.profiles.Filter
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.withContext

/**
 * Reads events, the schedule of a channel and its program now and next.
 *
 * @param live gives the channel card of an event, so that it is the same as everywhere else
 * @param display the thread of the reads for screens
 * @param zone the time zone of the device, for "until midnight"
 */
class RealProgramStore(
    private val database: AppDatabase,
    private val live: LiveStore,
    private val display: CoroutineContext,
    private val zone: () -> ZoneId,
) : ProgramStore {
    private val dao = database.programDao()

    override suspend fun events(filter: Filter, account: AccountId, scopes: List<Scope>, now: Long, sport: Sport?): List<EventRow> {
        val day = Instant.ofEpochSecond(now).atZone(zone()).toLocalDate()
        val found = withContext(display) {
            dao.events(
                account.value, scopes.map { it.key }, filter.adultLimit, filter.showsAdult, filter.ageLimit, sport?.number, now,
                today = day.atStartOfDay(zone()).toEpochSecond(),
                midnight = day.plusDays(1).atStartOfDay(zone()).toEpochSecond(),
                limit = Tunables.EVENTS_MAX,
            )
        }
        val cards = found.map { it.title }.distinct().associateWith { live.channelToPlay(filter, TitleId(it), now)?.card }
        return found.mapNotNull { event ->
            val card = cards[event.title] ?: return@mapNotNull null
            EventRow(card, event.name ?: card.name, event.start, event.stop, Sport.entries.find { it.number == event.sport })
        }
    }

    override suspend fun schedule(filter: Filter, title: TitleId, from: Long): Schedule = read {
        val guide = dao.guide(title.value, filter.adultLimit)
        Schedule(programs(filter, guide, from), timesChecked = guide?.timesChecked ?: true)
    }

    override suspend fun nowAndNext(filter: Filter, title: TitleId, now: Long): NowNext = read {
        val coming = programs(filter, dao.guide(title.value, filter.adultLimit), now, limit = 2)
        val current = coming.firstOrNull()?.takeIf { it.start <= now }
        NowNext(current, coming.getOrNull(if (current == null) 0 else 1))
    }

    /**
     * The programs that end after [from]. The guide channel changes at `fill_from`: before it the channel's own guide counts,
     * from it on the guide that fills the later days.
     */
    private suspend fun programs(filter: Filter, guide: FoundGuide?, from: Long, limit: Int = Int.MAX_VALUE): List<GridProgram> {
        if (guide == null) return emptyList()
        suspend fun of(channel: Long?, startFrom: Long = Long.MIN_VALUE, startBefore: Long = Long.MAX_VALUE) =
            channel?.let { dao.programs(it, from, startFrom, startBefore, limit) }.orEmpty()
        val fillFrom = guide.fillFrom
        val found = when {
            guide.fill == null || fillFrom == null -> of(guide.main)
            from >= fillFrom -> of(guide.fill)
            else -> of(guide.main, startBefore = fillFrom) + of(guide.fill, startFrom = fillFrom)
        }
        return found.take(limit).map { it.shownTo(filter) }
    }

    private fun FoundProgram.shownTo(filter: Filter): GridProgram {
        val locked = (adult && !filter.showsAdult) || (age != null && filter.ageLimit != null && age > filter.ageLimit)
        return GridProgram(
            start, stop,
            name = name.takeUnless { locked },
            description = description.takeUnless { locked },
            genre = genre.takeUnless { locked },
            isMatch = isMatch, locked = locked,
        )
    }

    private suspend fun <T> read(block: suspend () -> T): T = withContext(display) { database.withReadTransaction { block() } }

    private val Filter.adultLimit: Int get() = if (showsAdult) 1 else 0
}
