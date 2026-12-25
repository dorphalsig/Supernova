package app.suprnova.core.publicfiles

import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.common.Platform
import app.suprnova.core.common.SyncProblem
import java.io.File
import kotlinx.serialization.Serializable

interface PublicFiles {
    suspend fun download(address: String, target: File): FileResult             // writes to a second file, then renames
    suspend fun channelReference(folder: File): ChannelReference?                // null: missing or unreadable
    suspend fun guideSources(): List<GuideSource>                                // from guide-sources.json
}

sealed interface FileResult { data object Saved : FileResult; data class Failed(val problem: SyncProblem) : FileResult }

@Serializable data class GuideSource(
    val id: String, val scope: String, val countries: List<String>, val address: String, val priority: Int,
    val namePrefix: String = "", val nameSuffix: String = "", val clockReference: String? = null, val reserveFor: String? = null,
    val everyHours: Int = 24, val platform: Platform? = null, val condition: Condition? = null, val enabled: Boolean = true) {
    enum class Condition { SAVED_SCOPE_OR_LOCAL_CHANNEL }
}
