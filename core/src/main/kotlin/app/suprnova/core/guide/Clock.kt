package app.suprnova.core.guide

import app.suprnova.core.common.GuideEntry

// Not written yet, so these give nothing.
internal fun RealGuideRules.isSameSchedule(first: List<GuideEntry>, second: List<GuideEntry>, from: Long): Boolean =
    false

internal fun RealGuideRules.agreementOf(first: List<GuideEntry>, second: List<GuideEntry>, from: Long, hours: Int): Double? =
    null

internal fun RealGuideRules.clockGroupOf(programs: List<GuideEntry>): ClockGroup =
    ClockGroup.OTHER

internal fun RealGuideRules.learnedShifts(pairs: List<ComparedPair>): Map<ClockGroup, Int?> =
    emptyMap()
