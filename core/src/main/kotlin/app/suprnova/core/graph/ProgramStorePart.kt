package app.suprnova.core.graph

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.Sport
import app.suprnova.core.common.TitleId
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.EventRow
import app.suprnova.core.storage.NowNext
import app.suprnova.core.storage.ProgramStore
import app.suprnova.core.storage.Schedule

/** Knows no programs until the task of the program store writes it. The player asks it for every channel. */
internal fun programStorePart(graph: CoreGraph): ProgramStore = object : ProgramStore {
    override suspend fun events(filter: Filter, account: AccountId, scopes: List<Scope>, now: Long, sport: Sport?) = emptyList<EventRow>()
    override suspend fun schedule(filter: Filter, title: TitleId, from: Long) = Schedule(emptyList(), timesChecked = false)
    override suspend fun nowAndNext(filter: Filter, title: TitleId, now: Long) = NowNext(null, null)
}
