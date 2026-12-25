package app.suprnova.core.guide

import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.GuideNames

// Not written yet, so these give nothing.
internal fun RealGuideRules.guideMatcher(file: GuideFileFacts, guideChannels: List<GuideNames>): GuideMatcher =
    object : GuideMatcher {
        override fun find(channel: ChannelForGuide): Match = Match.None
    }

internal fun RealGuideRules.inventedCopiesOf(programs: Map<String, List<GuideEntry>>): Set<String> =
    emptySet()

internal fun RealGuideRules.fillerIdsOf(channels: List<ChannelForGuide>): Set<String> =
    emptySet()
