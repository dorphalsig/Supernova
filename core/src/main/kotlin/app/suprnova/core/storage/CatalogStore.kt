package app.suprnova.core.storage

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.Written

interface CatalogStore {
    suspend fun saveCategories(account: AccountId, type: ListType, categories: List<CategoryEntry>): Written<Unit>
    suspend fun saveEntries(account: AccountId, type: ListType, batch: List<ProviderEntry>): Written<SaveCount>
    suspend fun finishRead(account: AccountId, type: ListType, category: String?, ids: LongArray): Written<Int>   // entries deleted
    suspend fun listState(account: AccountId, type: ListType): ListState
    suspend fun saveListState(account: AccountId, type: ListType, state: ListState): Written<Unit>
    suspend fun categoryToCheck(account: AccountId, type: ListType, ids: LongArray): String?             // null: no check needed
    suspend fun categories(account: AccountId, type: ListType): List<CategoryEntry>                      // by position
    suspend fun counts(account: AccountId): Map<ListType, Int>                                           // stored entries
}

data class ListState(val byCategorySince: Long?, val failuresInARow: Int, val firstReadChecked: Boolean, val lastComplete: Long?, val emptySince: Long?)

data class SaveCount(val new: Int, val changed: Int, val same: Int)
