package app.suprnova.core.guide

import app.suprnova.core.common.GuideChannelId
import app.suprnova.core.common.GuideEntry

// Not written yet, so these give nothing.
internal fun RealGuideRules.placeholdersFor(channelNames: Map<String, List<String>>): Placeholders =
    object : Placeholders {
        override fun seen(program: GuideEntry) = Unit
        override fun isPlaceholder(program: GuideEntry) = false
    }

internal fun RealGuideRules.usableHoursOf(programs: List<GuideEntry>, from: Long, channelNames: List<String>): Double =
    0.0

internal fun RealGuideRules.chooseGuide(current: GuideChannelId?, pending: GuideChannelId?, candidates: List<Candidate>, agree: (GuideChannelId, GuideChannelId) -> Double?): Choice =
    Choice(current, pending, null, null)
