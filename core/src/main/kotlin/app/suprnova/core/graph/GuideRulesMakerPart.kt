package app.suprnova.core.graph

import app.suprnova.core.guide.GuideRulesMaker
import app.suprnova.core.guide.RealGuideRulesMaker

internal fun guideRulesMakerPart(graph: CoreGraph): GuideRulesMaker = RealGuideRulesMaker(graph.nameIndexMaker, graph.ruleTables)
