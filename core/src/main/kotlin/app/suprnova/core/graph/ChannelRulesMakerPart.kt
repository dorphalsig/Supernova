package app.suprnova.core.graph

import app.suprnova.core.catalog.ChannelRulesMaker
import app.suprnova.core.catalog.RealChannelRulesMaker

internal fun channelRulesMakerPart(graph: CoreGraph): ChannelRulesMaker =
    RealChannelRulesMaker(graph.nameIndexMaker, graph.ruleTables, graph.sportRules)
