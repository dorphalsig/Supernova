package app.suprnova.core.guide

import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.ProgramType

// Not written yet, so these give nothing.
internal fun RealGuideRules.typeOf(program: GuideEntry, channelCategories: List<String>): TypedProgram =
    TypedProgram(ProgramType.UNKNOWN, false, null, false)
