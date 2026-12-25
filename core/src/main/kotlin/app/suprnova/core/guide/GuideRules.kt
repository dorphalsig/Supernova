package app.suprnova.core.guide

import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.common.GuideChannelId
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.GuideNames
import app.suprnova.core.common.Platform
import app.suprnova.core.common.ProgramType
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic

// guide
interface GuideRules {
    fun matcher(file: GuideFileFacts, guideChannels: List<GuideNames>): GuideMatcher
    fun inventedCopies(programs: Map<String, List<GuideEntry>>): Set<String>        // entries to ignore
    fun platform(channel: ChannelForGuide, platforms: List<Platform>): Platform?
    fun clearlyDiffer(first: List<GuideEntry>, second: List<GuideEntry>): Boolean
    fun sameSchedule(first: List<GuideEntry>, second: List<GuideEntry>, from: Long): Boolean
    fun agreement(first: List<GuideEntry>, second: List<GuideEntry>, from: Long, hours: Int): Double?   // null: too little to compare
    fun fillerIds(channels: List<ChannelForGuide>): Set<String>
    fun clockGroup(programs: List<GuideEntry>): ClockGroup
    fun learnShifts(pairs: List<ComparedPair>): Map<ClockGroup, Int?>              // minutes to subtract. null: not clear
    fun placeholders(channelNames: Map<String, List<String>>): Placeholders         // names by xmltvId
    fun usableHours(programs: List<GuideEntry>, from: Long, channelNames: List<String>): Double
    fun choose(current: GuideChannelId?, pending: GuideChannelId?, candidates: List<Candidate>,
               agree: (GuideChannelId, GuideChannelId) -> Double?): Choice              // agreement of two candidates, asked only when needed
    fun type(program: GuideEntry, channelCategories: List<String>): TypedProgram   // iptv-org categories of the channel
}

interface GuideRulesMaker { fun make(reference: ChannelReference): GuideRules }

data class GuideFileFacts(val isProvider: Boolean, val countries: List<String>, val namePrefix: String, val nameSuffix: String)

interface Placeholders {                                                    // for one file. The first pass shows it every program, the second pass asks
    fun seen(program: GuideEntry)
    fun isPlaceholder(program: GuideEntry): Boolean                         // also longer than LONGEST_PROGRAM
}

interface GuideMatcher { fun find(channel: ChannelForGuide): Match }

sealed interface Match {
    data class Found(val xmltvIds: List<String>, val byNameOnly: Boolean) : Match   // several: they count only if all have the same schedule
    data class Suggestion(val xmltvId: String) : Match
    data object None : Match
}

data class ChannelForGuide(val title: TitleId, val name: String, val rawName: String, val category: String, val topic: Topic, val country: String?,
                           val iptvOrgChannel: String?, val guideId: String?)

data class ComparedPair(val group: ClockGroup, val trusted: List<GuideEntry>, val public: List<GuideEntry>)

enum class ClockGroup { DESCRIPTION_REPEATS_TITLE, OTHER }

data class Candidate(val guideChannel: GuideChannelId, val order: Int, val usableHours: Double, val lastStop: Long)

data class Choice(val use: GuideChannelId?, val pending: GuideChannelId?, val fill: GuideChannelId?, val fillFrom: Long?)

data class TypedProgram(val type: ProgramType, val isMatch: Boolean, val genre: String?, val adult: Boolean)
