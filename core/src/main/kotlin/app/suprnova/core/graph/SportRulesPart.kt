package app.suprnova.core.graph

import app.suprnova.core.catalog.RealSportRules
import app.suprnova.core.catalog.SportRules

internal fun sportRulesPart(graph: CoreGraph): SportRules = RealSportRules(graph.ruleTables)
