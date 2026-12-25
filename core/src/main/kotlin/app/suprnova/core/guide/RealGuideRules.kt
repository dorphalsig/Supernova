package app.suprnova.core.guide

import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.catalog.NameIndex
import app.suprnova.core.catalog.NameIndexMaker
import app.suprnova.core.catalog.RuleTables
import app.suprnova.core.common.GuideChannelId
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.GuideNames
import app.suprnova.core.common.Platform

/**
 * Passes each function on to a file of its own: Match.kt, Platforms.kt, Clock.kt, Choice.kt and ProgramTypes.kt. The task that
 * writes a rule changes only that file. The functions there get this object and so reach the tables.
 */
class RealGuideRules(
    internal val reference: ChannelReference,
    names: NameIndexMaker,
    internal val tables: RuleTables,
) : GuideRules {
    /** Made at first use and dropped with these rules, so the tables use memory only while guides are worked on. */
    internal val index: NameIndex by lazy { names.make(reference) }

    override fun matcher(file: GuideFileFacts, guideChannels: List<GuideNames>): GuideMatcher =
        guideMatcher(file, guideChannels)

    override fun inventedCopies(programs: Map<String, List<GuideEntry>>): Set<String> =
        inventedCopiesOf(programs)

    override fun platform(channel: ChannelForGuide, platforms: List<Platform>): Platform? =
        platformOf(channel, platforms)

    override fun clearlyDiffer(first: List<GuideEntry>, second: List<GuideEntry>): Boolean =
        schedulesClearlyDiffer(first, second)

    override fun sameSchedule(first: List<GuideEntry>, second: List<GuideEntry>, from: Long): Boolean =
        isSameSchedule(first, second, from)

    override fun agreement(first: List<GuideEntry>, second: List<GuideEntry>, from: Long, hours: Int): Double? =
        agreementOf(first, second, from, hours)

    override fun fillerIds(channels: List<ChannelForGuide>): Set<String> =
        fillerIdsOf(channels)

    override fun clockGroup(programs: List<GuideEntry>): ClockGroup =
        clockGroupOf(programs)

    override fun learnShifts(pairs: List<ComparedPair>): Map<ClockGroup, Int?> =
        learnedShifts(pairs)

    override fun placeholders(channelNames: Map<String, List<String>>): Placeholders =
        placeholdersFor(channelNames)

    override fun usableHours(programs: List<GuideEntry>, from: Long, channelNames: List<String>): Double =
        usableHoursOf(programs, from, channelNames)

    override fun choose(current: GuideChannelId?, pending: GuideChannelId?, candidates: List<Candidate>, agree: (GuideChannelId, GuideChannelId) -> Double?): Choice =
        chooseGuide(current, pending, candidates, agree)

    override fun type(program: GuideEntry, channelCategories: List<String>): TypedProgram =
        typeOf(program, channelCategories)
}

class RealGuideRulesMaker(private val names: NameIndexMaker, private val tables: RuleTables) : GuideRulesMaker {
    override fun make(reference: ChannelReference): GuideRules = RealGuideRules(reference, names, tables)
}
