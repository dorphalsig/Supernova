package app.suprnova.core.graph

import app.suprnova.core.common.AccountId
import app.suprnova.core.profiles.Filter
import app.suprnova.core.common.TitleId
import app.suprnova.core.sync.ShortGuide

/** Loads nothing until the task of the short guide writes it. */
internal fun shortGuidePart(graph: CoreGraph): ShortGuide = object : ShortGuide {
    override suspend fun load(filter: Filter, account: AccountId, titles: List<TitleId>) = Unit
}
