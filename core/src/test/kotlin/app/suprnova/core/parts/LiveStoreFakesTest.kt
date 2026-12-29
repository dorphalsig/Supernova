package app.suprnova.core.parts

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.Scope
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.common.Written
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.FavoriteMove
import app.suprnova.core.storage.GridPage
import app.suprnova.core.storage.ListFacts
import app.suprnova.core.storage.NowNext
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PageRequest
import app.suprnova.core.storage.PictureFacts
import app.suprnova.core.storage.Profile
import app.suprnova.core.storage.Schedule
import app.suprnova.core.storage.ScopeCount
import app.suprnova.core.storage.SortBasis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import app.suprnova.core.catalog.ChannelTitle
import app.suprnova.core.catalog.RawChannel
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.common.SeriesTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fakes of the live TV, picture, program, settings, title and user storage. */
class LiveStoreFakesTest {
    private val account = AccountId(1)
    private val profile = ProfileId(1)
    private val filter = Filter(profile, false, false, null)
    private val list = OpenList(ChannelList.All(emptyList()), false)
    private val request = PageRequest(account, list, null, 0L, 1L, 0L)

    @Test
    fun liveStore() {
        val calls = Calls()
        val fake = FakeLiveStore(calls)
        calls.set("scopes", flowOf(listOf(ScopeCount(Scope.Everything, 0))))
        calls.set("topics", flowOf(emptyList<app.suprnova.core.storage.TopicRow>()))
        calls.set("facts", ListFacts(0, 0, null, 0))
        calls.set("page", GridPage(emptyList(), null, null))
        calls.set("find", null)
        calls.set("chips", emptyList<app.suprnova.core.storage.Chip>())
        calls.set("channelToPlay", null)
        calls.set("channelByNumber", null)
        calls.set("neighbor", TitleId(2))
        calls.set("changes", MutableStateFlow(Unit))
        runBlocking {
            assertEquals(1, fake.scopes(filter, account).first().size)
            assertTrue(fake.topics(filter, account, listOf(Scope.Everything)).first().isEmpty())
            assertEquals(0, fake.facts(filter, account, list.list, 0L).channels)
            assertEquals(GridPage(emptyList(), null, null), fake.page(filter, request))
            assertNull(fake.find(filter, request, TitleId(1)))
            assertTrue(fake.chips(filter, account, emptyList(), Topic.SPORTS, 0L).isEmpty())
            assertNull(fake.channelToPlay(filter, TitleId(1), 0L))
            assertNull(fake.channelByNumber(filter, account, 1))
            assertEquals(TitleId(2), fake.neighbor(filter, account, list, 0L, TitleId(1), 1))
        }
        assertEquals(Unit, runBlocking { fake.changes.first() })
        assertEquals(
            listOf("scopes", "topics", "facts", "page", "find", "chips", "channelToPlay", "channelByNumber", "neighbor", "changes"),
            calls.names(),
        )
        assertNoAnswer("page") { runBlocking { FakeLiveStore().page(filter, request) } }
    }

    @Test
    fun pictureStore() {
        val calls = Calls()
        val fake = FakePictureStore(calls)
        calls.set("facts", PictureFacts(null, true))
        calls.set("failed", Written.Ok(Unit))
        calls.set("saveDarkPlate", Written.Ok(Unit))
        runBlocking {
            assertEquals(PictureFacts(null, true), fake.facts("https://pictures.example.test/a.png"))
            assertEquals(Written.Ok(Unit), fake.failed("https://pictures.example.test/a.png", 1L))
            assertEquals(Written.Ok(Unit), fake.saveDarkPlate("https://pictures.example.test/a.png", true))
        }
        assertEquals(listOf("facts", "failed", "saveDarkPlate"), calls.names())
        assertNoAnswer("facts") { runBlocking { FakePictureStore().facts("a") } }
    }

    @Test
    fun programStore() {
        val calls = Calls()
        val fake = FakeProgramStore(calls)
        calls.set("events", emptyList<app.suprnova.core.storage.EventRow>())
        calls.set("schedule", Schedule(emptyList(), false))
        calls.set("nowAndNext", NowNext(null, null))
        runBlocking {
            assertTrue(fake.events(filter, account, listOf(Scope.Everything), 0L, null).isEmpty())
            assertEquals(Schedule(emptyList(), false), fake.schedule(filter, TitleId(1), 0L))
            assertEquals(NowNext(null, null), fake.nowAndNext(filter, TitleId(1), 0L))
        }
        assertEquals(listOf("events", "schedule", "nowAndNext"), calls.names())
        assertNoAnswer("schedule") { runBlocking { FakeProgramStore().schedule(filter, TitleId(1), 0L) } }
    }

    @Test
    fun settings() {
        val calls = Calls()
        val fake = FakeSettings(calls)
        calls.set("flag", MutableStateFlow(false))
        calls.set("set", Written.Ok(Unit))
        calls.set("get", "1")
        assertFalse(fake.flag(SettingName.DEBUG_LOG).value)
        runBlocking {
            assertEquals(Written.Ok(Unit), fake.set(SettingName.PIN_FAILURES, "0"))
            assertEquals("1", fake.get(SettingName.PIN_FAILURES))
        }
        assertEquals(listOf("flag", "set", "get"), calls.names())
        assertNoAnswer("flag") { FakeSettings().flag(SettingName.DEBUG_LOG) }
    }

    @Test
    fun titleStore() {
        val calls = Calls()
        val fake = FakeTitleStore(calls)
        val basis = SortBasis(1, 1L)
        calls.set("rawChannels", emptyList<RawChannel>())
        calls.set("seriesTitles", listOf(SeriesTitle("Show", null)))
        calls.set("sortingDue", true)
        calls.set("saveChannels", Written.Ok(Unit))
        runBlocking {
            assertTrue(fake.rawChannels(account).isEmpty())
            assertEquals("Show", fake.seriesTitles(account).single().name)
            assertTrue(fake.sortingDue(account, basis))
            assertEquals(Written.Ok(Unit), fake.saveChannels(account, basis, emptyList<SortedChannel>(), emptyList<ChannelTitle>()))
        }
        assertEquals(listOf("rawChannels", "seriesTitles", "sortingDue", "saveChannels"), calls.names())
        assertNoAnswer("sortingDue") { runBlocking { FakeTitleStore().sortingDue(account, basis) } }
    }

    @Test
    fun userStore() {
        val calls = Calls()
        val fake = FakeUserStore(calls)
        val owner = Profile(profile, ProfileType.OWNER, "", 0, false, null, null, null, null, null, null, emptyList())
        calls.set("createOwner", Written.Ok(profile))
        calls.set("addFavorite", Written.Ok(Unit))
        calls.set("removeFavorite", Written.Ok(Unit))
        calls.set("moveFavorites", Written.Ok(Unit))
        calls.set("removeGoneFavorite", Written.Ok(Unit))
        calls.set("watched", Written.Ok(Unit))
        calls.set("profile", flowOf(owner))
        calls.set("saveScopes", Written.Ok(Unit))
        calls.set("saveLastScope", Written.Ok(Unit))
        calls.set("savePlayerLanguages", Written.Ok(Unit))
        calls.set("countriesInUse", emptyList<app.suprnova.core.storage.CountryInUse>())
        runBlocking {
            assertEquals(Written.Ok(profile), fake.createOwner())
            assertEquals(Written.Ok(Unit), fake.addFavorite(profile, TitleId(1)))
            assertEquals(Written.Ok(Unit), fake.removeFavorite(profile, TitleId(1)))
            assertEquals(Written.Ok(Unit), fake.moveFavorites(profile, listOf(FavoriteMove(1L, 2L, true))))
            assertEquals(Written.Ok(Unit), fake.removeGoneFavorite(profile, 1L))
            assertEquals(Written.Ok(Unit), fake.watched(profile, TitleId(1), 0L))
            assertEquals(owner, fake.profile(profile).first())
            assertEquals(Written.Ok(Unit), fake.saveScopes(profile, listOf(Scope.Everything)))
            assertEquals(Written.Ok(Unit), fake.saveLastScope(profile, "*"))
            assertEquals(Written.Ok(Unit), fake.savePlayerLanguages(profile, "en", null))
            assertTrue(fake.countriesInUse().isEmpty())
        }
        assertEquals(
            listOf("createOwner", "addFavorite", "removeFavorite", "moveFavorites", "removeGoneFavorite", "watched", "profile",
                "saveScopes", "saveLastScope", "savePlayerLanguages", "countriesInUse"),
            calls.names(),
        )
        assertNoAnswer("createOwner") { runBlocking { FakeUserStore().createOwner() } }
    }
}
