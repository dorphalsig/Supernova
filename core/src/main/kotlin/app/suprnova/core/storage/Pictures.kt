package app.suprnova.core.storage

import app.suprnova.core.common.Written
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

interface PictureStore {
    suspend fun facts(address: String): PictureFacts?                         // address with marks
    suspend fun failed(address: String, at: Long): Written<Unit>
    suspend fun saveDarkPlate(address: String, dark: Boolean): Written<Unit>
}

data class PictureFacts(val failedAt: Long?, val darkPlate: Boolean?)

/**
 * What is known about picture addresses, in the table `picture`. Each write keeps the other fact of the address.
 *
 * @param store the thread for writing
 */
class RealPictureStore(
    private val database: AppDatabase,
    private val cleanup: Cleanup,
    private val store: CoroutineDispatcher,
) : PictureStore {
    private val dao = database.pictureDao()

    override suspend fun facts(address: String): PictureFacts? = dao.picture(address)?.let { PictureFacts(it.failedAt, it.darkPlate) }

    override suspend fun failed(address: String, at: Long): Written<Unit> = change(address) { it.copy(failedAt = at) }

    override suspend fun saveDarkPlate(address: String, dark: Boolean): Written<Unit> = change(address) { it.copy(darkPlate = dark) }

    private suspend fun change(address: String, change: (PictureRow) -> PictureRow): Written<Unit> = withContext(store) {
        database.write(cleanup) { dao.put(change(dao.picture(address) ?: PictureRow(address))) }
    }
}
