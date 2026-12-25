package app.suprnova.core.catalog

import app.suprnova.core.common.SeriesTitle
import java.time.LocalDate
import java.time.ZoneId

/**
 * Passes each function on to a file of its own: Clean.kt, Sort.kt and Titles.kt. The task that writes a rule changes only
 * that file. The functions there get this object and so reach the tables.
 */
class RealChannelRules(
    internal val reference: ChannelReference,
    names: NameIndexMaker,
    internal val tables: RuleTables,
    internal val sports: SportRules,
) : ChannelRules {
    /** Made at first use and dropped with these rules, so the tables use memory only during a sorting. */
    internal val index: NameIndex by lazy { names.make(reference) }

    override fun clean(raw: List<RawChannel>, today: LocalDate, zone: ZoneId): List<CleanChannel> = cleanChannels(raw, today, zone)

    override fun sort(channels: List<CleanChannel>, seriesTitles: List<SeriesTitle>): List<SortedChannel> = sortChannels(channels, seriesTitles)

    override fun titles(channels: List<SortedChannel>): List<ChannelTitle> = channelTitles(channels)
}
