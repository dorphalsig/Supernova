package app.suprnova.core.storage

import app.suprnova.core.common.Written

interface PictureStore {
    suspend fun facts(address: String): PictureFacts?                         // address with marks
    suspend fun failed(address: String, at: Long): Written<Unit>
    suspend fun saveDarkPlate(address: String, dark: Boolean): Written<Unit>
}

data class PictureFacts(val failedAt: Long?, val darkPlate: Boolean?)
