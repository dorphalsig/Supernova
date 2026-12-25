package app.suprnova.core.parts

import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.common.GuideChannelId
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.GuideNames
import app.suprnova.core.common.Platform
import app.suprnova.core.guide.Candidate
import app.suprnova.core.guide.ChannelForGuide
import app.suprnova.core.guide.Choice
import app.suprnova.core.guide.ClockGroup
import app.suprnova.core.guide.ComparedPair
import app.suprnova.core.guide.GuideFileFacts
import app.suprnova.core.guide.GuideMatcher
import app.suprnova.core.guide.GuideRules
import app.suprnova.core.guide.GuideRulesMaker
import app.suprnova.core.guide.Match
import app.suprnova.core.guide.Placeholders
import app.suprnova.core.guide.TypedProgram

class FakeGuideRules(val calls: Calls = Calls()) : GuideRules {
    override fun matcher(file: GuideFileFacts, guideChannels: List<GuideNames>): GuideMatcher = calls.answer("matcher", file, guideChannels)
    override fun inventedCopies(programs: Map<String, List<GuideEntry>>): Set<String> = calls.answer("inventedCopies", programs)
    override fun platform(channel: ChannelForGuide, platforms: List<Platform>): Platform? = calls.answer("platform", channel, platforms)
    override fun clearlyDiffer(first: List<GuideEntry>, second: List<GuideEntry>): Boolean = calls.answer("clearlyDiffer", first, second)
    override fun sameSchedule(first: List<GuideEntry>, second: List<GuideEntry>, from: Long): Boolean =
        calls.answer("sameSchedule", first, second, from)
    override fun agreement(first: List<GuideEntry>, second: List<GuideEntry>, from: Long, hours: Int): Double? =
        calls.answer("agreement", first, second, from, hours)
    override fun fillerIds(channels: List<ChannelForGuide>): Set<String> = calls.answer("fillerIds", channels)
    override fun clockGroup(programs: List<GuideEntry>): ClockGroup = calls.answer("clockGroup", programs)
    override fun learnShifts(pairs: List<ComparedPair>): Map<ClockGroup, Int?> = calls.answer("learnShifts", pairs)
    override fun placeholders(channelNames: Map<String, List<String>>): Placeholders = calls.answer("placeholders", channelNames)
    override fun usableHours(programs: List<GuideEntry>, from: Long, channelNames: List<String>): Double =
        calls.answer("usableHours", programs, from, channelNames)
    override fun choose(
        current: GuideChannelId?, pending: GuideChannelId?, candidates: List<Candidate>,
        agree: (GuideChannelId, GuideChannelId) -> Double?,
    ): Choice = calls.answer("choose", current, pending, candidates, agree)
    override fun type(program: GuideEntry, channelCategories: List<String>): TypedProgram = calls.answer("type", program, channelCategories)
}

class FakeGuideRulesMaker(val calls: Calls = Calls()) : GuideRulesMaker {
    override fun make(reference: ChannelReference): GuideRules = calls.answer("make", reference)
}

class FakePlaceholders(val calls: Calls = Calls()) : Placeholders {
    override fun seen(program: GuideEntry) = calls.done("seen", program)
    override fun isPlaceholder(program: GuideEntry): Boolean = calls.answer("isPlaceholder", program)
}

class FakeGuideMatcher(val calls: Calls = Calls()) : GuideMatcher {
    override fun find(channel: ChannelForGuide): Match = calls.answer("find", channel)
}
