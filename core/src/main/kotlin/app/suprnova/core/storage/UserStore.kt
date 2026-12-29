package app.suprnova.core.storage

import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.Scope
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Written
import kotlinx.coroutines.flow.Flow

interface UserStore {
    suspend fun createOwner(): Written<ProfileId>                             // name "", the screens show a text resource. An owner that exists already is returned
    suspend fun addFavorite(profile: ProfileId, title: TitleId): Written<Unit>
    suspend fun removeFavorite(profile: ProfileId, title: TitleId): Written<Unit>
    suspend fun moveFavorites(profile: ProfileId, moves: List<FavoriteMove>): Written<Unit>   // all in one transaction, in this order
    suspend fun removeGoneFavorite(profile: ProfileId, savedEntry: Long): Written<Unit>
    suspend fun watched(profile: ProfileId, title: TitleId, at: Long): Written<Unit>
    fun profile(id: ProfileId): Flow<Profile>
    suspend fun saveScopes(profile: ProfileId, scopes: List<Scope>): Written<Unit>
    suspend fun saveLastScope(profile: ProfileId, scope: String): Written<Unit>              // a Scope.key, or "mine"
    /** The language chosen in Movies: a code, "" for "Not stated", `*` for all. */
    suspend fun saveMovieLanguage(profile: ProfileId, language: String): Written<Unit>
    suspend fun savePlayerLanguages(profile: ProfileId, audio: String?, subtitles: String?): Written<Unit>
    suspend fun countriesInUse(): List<CountryInUse>                          // of the favorites and the history of all profiles
}

data class FavoriteMove(val savedEntry: Long, val neighbor: Long, val above: Boolean)   // directly above or below a visible neighbor

data class CountryInUse(val country: String, val hasLocalChannel: Boolean)

data class Profile(val id: ProfileId, val type: ProfileType, val name: String, val avatarSeed: Int, val pinLocked: Boolean, val ageLimit: Int?,
                   val lastScope: String?, val eveningMinutes: Int?, val audioLanguage: String?, val subtitleLanguage: String?, val movieLanguage: String?, val scopes: List<Scope>)
