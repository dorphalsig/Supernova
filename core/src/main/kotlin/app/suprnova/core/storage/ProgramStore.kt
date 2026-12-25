package app.suprnova.core.storage

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.Sport
import app.suprnova.core.common.TitleId
import app.suprnova.core.profiles.Filter

interface ProgramStore {
    suspend fun events(filter: Filter, account: AccountId, scopes: List<Scope>, now: Long, sport: Sport?): List<EventRow>   // sport null: all
    suspend fun schedule(filter: Filter, title: TitleId, from: Long): Schedule
    suspend fun nowAndNext(filter: Filter, title: TitleId, now: Long): NowNext
}
