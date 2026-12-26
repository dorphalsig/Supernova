package app.suprnova.core.graph

import app.suprnova.core.catalog.SportRules

/** Knows no sport until the task of the sport rules writes it, so no channel gets a sport chip. */
internal fun sportRulesPart(graph: CoreGraph): SportRules = object : SportRules {
    override fun find(title: String, genres: List<String>, channel: String, country: String?, description: String) = null
}
