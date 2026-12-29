package app.suprnova.core.common

import java.io.IOException
import kotlin.time.Duration
import kotlinx.serialization.Serializable

@JvmInline value class AccountId(val value: Long)

@JvmInline value class TitleId(val value: Long)

@JvmInline value class ListingId(val value: Long)

@JvmInline value class MovieId(val value: Long)          // the ID of the movie's listing. A later story gives it another number. Never stored

@JvmInline value class ProfileId(val value: Long)

@JvmInline value class GuideChannelId(val value: Long)

@JvmInline value class ServerNumber(val value: Int)      // place in the account's list, from 1. Safe for the log

sealed interface Scope {
    val key: String                                        // as stored in live.scope
    data object Everything : Scope { override val key = "*" }
    data class Country(val code: String) : Scope { override val key get() = "c:$code" }
    data class Area(val name: String) : Scope { override val key get() = "a:$name" }
}

data class Login(val username: String, val password: String) { override fun toString() = "Login" }

class ServerAddress(val number: ServerNumber, val url: String) { override fun toString() = "server ${number.value}" }

class HostRefusedException(val reason: Reason) : IOException() { enum class Reason { NOT_ALLOWED, HOME_NETWORK, HTTPS_TO_HTTP } }   // thrown by the clients of hosts

/** As a tag of a request: how long its answer may take to begin, in place of the limit of the client. */
class StartLimit(val time: Duration)

data class AccountFacts(val expiresAt: Long?, val maxConnections: Int, val activeConnections: Int,
                        val allowsTs: Boolean, val allowsHls: Boolean)

enum class StreamFormat { TS, HLS }

data class CategoryEntry(val providerId: String, val name: String)

sealed interface VaultResult<out T> {
    data class Ok<T>(val value: T) : VaultResult<T>
    data object Unreadable : VaultResult<Nothing>
    data object PassRefused : VaultResult<Nothing>
}

sealed interface Written<out T> {                                            // the result of every write to the database
    data class Ok<T>(val value: T) : Written<T>
    data object StorageFull : Written<Nothing>
}

data class ProviderEntry(
    val id: Long, val name: String, val number: Int?,
    val picture: String?,                                                    // already with marks, see Addresses
    val added: Long?, val categories: List<String>, val adult: AdultField,
    val guideId: String?, val isRadio: Boolean, val catchUpDays: Int,
    val year: Int?, val tmdbId: Long?, val rating: Double?, val genre: String?, val extension: String?,
    val fingerprint: Long)

enum class AdultField { MISSING, NO, YES }                                 // unreadable arrives as YES

data class SeriesTitle(val name: String, val genre: String?)

data class CountryState(val code: String, val name: String)                // ISO 3166-2 and the name from subdivisions.csv

data class LogoSource(val account: AccountId, val provider: String?, val iptvOrg: String?, val letters: String)

/** What the provider tells about one movie. Every field may be missing. The addresses have marks, see `Addresses`. */
data class MovieDetails(val plot: String?, val cast: String?, val genre: String?, val year: Int?, val rating: Double?, val seconds: Int?,
                        val picture: String?, val backdrop: String?, val extension: String?)

data class PosterSource(val account: AccountId, val address: String?, val title: String)       // address with marks

data class GuideEntry(val xmltvId: String, val start: Long, val stop: Long, val title: String, val description: String,
                      val categories: List<String>, val episodeNumbers: List<Pair<String, String>>, val date: String?, val age: Int?)

class Message(val id: Int, val values: List<Any> = emptyList(), val count: Int? = null)   // a text of the app. With count, id names a plural

enum class DeviceType { TV, TABLET }

enum class Feature { GUIDE, PLAYER_PANELS, SETTINGS, SAVED_REGIONS }

data class GuideNames(val xmltvId: String, val names: List<String>)          // one channel entry of a guide file, names as in the file

@Serializable data class Platform(val name: String, val prefixes: List<String> = emptyList(), val words: List<String> = emptyList())   // of a guide source

interface DeviceFacts {                                                    // what the parts ask Android about the device
    val type: DeviceType
    val country: String                                                    // ISO code of the device's region. "" if unknown
    val languages: List<String>                                            // Locale.language of each language in the device's settings, in their order. Read anew each time
    val totalMemory: Long                                                  // bytes, ActivityManager.MemoryInfo.totalMem
    val hasNetwork: Boolean                                                // ConnectivityManager has an active network
    val appVersion: String                                                 // ends in "-test" in a test build
}

enum class SyncProblem(val number: Int) {
    NO_ANSWER(0), WRONG_LOGIN(1), EXPIRED(2), TOO_MANY_REQUESTS(3), REFUSED(4), NOT_A_LIST(5), BROKEN_OFF(6),
    EMPTY(7), INTERRUPTED(8), HOST_REFUSED(9), STORAGE_FULL(10), LOGIN_UNREADABLE(11), BAD_FILE(12), NOT_NOW(13)
}

enum class ListType(val number: Int) { LIVE(0), MOVIE(1), SERIES(2) }

enum class AccountStatus(val number: Int) { ACTIVE(0), EXPIRED(1), LOGIN_REFUSED(2) }

enum class ProfileType(val number: Int) { OWNER(0), STANDARD(1), KIDS(2), ADULT(3) }

enum class Quality(val number: Int) { NONE(0), SD(1), HD(2), FHD(3), UHD_4K(4), UHD_8K(5) }

enum class Slot(val number: Int) { NONE(0), EVENT(1), UNNAMED(2), EMPTY(3), OVER(4) }

enum class ProgramType(val number: Int) { UNKNOWN(0), MOVIE(1), EPISODE(2), SPORT(3), NEWS(4), OTHER(5) }

enum class HostPurpose(val number: Int) { PICTURE(0), PROVIDER(1), STREAM(2), PUBLIC_FILE(3) }

enum class Sport(val number: Int) { FOOTBALL(1), AMERICAN_FOOTBALL(2), BASKETBALL(3), HANDBALL(4), VOLLEYBALL(5), ICE_HOCKEY(6), TENNIS(7), PADEL(8), GOLF(9), MOTORSPORT(10), CYCLING(11), CRICKET(12), RUGBY(13), BASEBALL(14), BOXING(15), WRESTLING(16), DARTS(17), SNOOKER(18), ATHLETICS(19), SWIMMING(20), HORSES(21), WINTER_SPORTS(22) }

enum class Topic(val number: Int) { ENTERTAINMENT(1), MOVIES(2), SPORTS(3), NEWS(4), KIDS(5), DOCUMENTARY(6), LIFESTYLE(7), MUSIC(8), RELIGION(9), SHOPPING(10), LOCAL(11), ALWAYS_ON(12), RADIO(13), OTHER(14), EVENT_SLOT(15), UNNAMED_SLOT(16) }

enum class SyncStep(val number: Int) { LOGIN_CHECK(0), CONFIG_FILE(1), LIVE_CATEGORIES(2), MOVIE_CATEGORIES(3), SERIES_CATEGORIES(4), CHANNELS(5), CHANNEL_REFERENCE(6), SORT_CHANNELS(7), MOVIES(8), SERIES(9), PROVIDER_GUIDE(10), PUBLIC_GUIDE(11), CLEANUP(12) }

enum class SettingName { SETUP_FINISHED, PLAYER_HINT_SEEN, PRIVACY_NOTICE_SEEN, LOW_MEMORY_NOTICE_SEEN, ACCOUNT_IN_USE, PROFILE_IN_USE, PUBLIC_GUIDES, CHANNEL_REFERENCE, PROVIDER_PICTURES, ONLY_WITH_GUIDE, DEBUG_LOG, PIN_FAILURES, PIN_WAIT_STARTED, PIN_WAIT_BOOT }
