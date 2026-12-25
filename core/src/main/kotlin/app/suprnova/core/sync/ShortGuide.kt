package app.suprnova.core.sync

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.TitleId
import app.suprnova.core.profiles.Filter

interface ShortGuide { suspend fun load(filter: Filter, account: AccountId, titles: List<TitleId>) }   // on-screen request, result through LiveStore
