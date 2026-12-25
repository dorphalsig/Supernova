package app.suprnova.core.guide

import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.Platform

// Not written yet, so these give nothing.
internal fun RealGuideRules.platformOf(channel: ChannelForGuide, platforms: List<Platform>): Platform? =
    null

internal fun RealGuideRules.schedulesClearlyDiffer(first: List<GuideEntry>, second: List<GuideEntry>): Boolean =
    false
