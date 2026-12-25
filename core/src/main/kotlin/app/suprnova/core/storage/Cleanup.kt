package app.suprnova.core.storage

import app.suprnova.core.common.Written

interface Cleanup {
    suspend fun weekly(): Written<Unit>                                       // the row "Every 7 days" of the delete rules
    suspend fun freeSpace(): Boolean                                          // the row "The storage is full". false: nothing left to delete
}
