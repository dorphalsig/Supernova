package app.suprnova.core.parts

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.GuideChannelId
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.GuideNames
import app.suprnova.core.common.HostPurpose
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Written
import app.suprnova.core.guide.Choice
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.DueStep
import app.suprnova.core.storage.GuideRefresh
import app.suprnova.core.storage.JobState
import app.suprnova.core.storage.ListState
import app.suprnova.core.storage.SaveCount
import app.suprnova.core.storage.StoredCandidate
import app.suprnova.core.storage.StoredHost
import app.suprnova.core.storage.StoredProgram
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fakes of the storage interfaces. Each fake answers with what the test sets. */
class StoreFakesTest {
    private val account = AccountId(1)
    private val refresh = GuideRefresh(1L, "key", 1L)
    private val step = DueStep(account, SyncStep.CHANNELS)

    @Test
    fun accountStore() {
        val calls = Calls()
        val fake = FakeAccountStore(calls)
        calls.set("create", Written.Ok(account))
        calls.set("delete", Written.Ok(Unit))
        calls.set("account", flowOf<Account?>(null))
        calls.set("saveFacts", Written.Ok(Unit))
        calls.set("saveCatalogCounts", Written.StorageFull)
        calls.set("saveServers", Written.Ok(true))
        calls.set("lastWorked", ServerNumber(1))
        calls.set("saveWorked", Written.Ok(Unit))
        val facts = AccountFacts(null, 2, 0, true, true)
        runBlocking {
            assertEquals(Written.Ok(account), fake.create("name", listOf("a"), ServerNumber(1), facts))
            assertEquals(Written.Ok(Unit), fake.delete(account))
            fake.deleteUnfinished()
            assertNull(fake.account(account).first())
            assertEquals(Written.Ok(Unit), fake.saveFacts(account, AccountStatus.ACTIVE, facts))
            assertEquals(Written.StorageFull, fake.saveCatalogCounts(account, true))
            assertEquals(Written.Ok(true), fake.saveServers(Pass(Purpose.SETUP), account, listOf("a")))
            assertEquals(ServerNumber(1), fake.lastWorked(account))
            assertEquals(Written.Ok(Unit), fake.saveWorked(account, ServerNumber(1)))
        }
        assertEquals(
            listOf("create", "delete", "deleteUnfinished", "account", "saveFacts", "saveCatalogCounts", "saveServers",
                "lastWorked", "saveWorked"),
            calls.names(),
        )
        assertNoAnswer("lastWorked") { runBlocking { FakeAccountStore().lastWorked(account) } }
    }

    @Test
    fun catalogStore() {
        val calls = Calls()
        val fake = FakeCatalogStore(calls)
        val ids = longArrayOf(1L)
        calls.set("saveCategories", Written.Ok(Unit))
        calls.set("saveEntries", Written.Ok(SaveCount(1, 0, 0)))
        calls.set("finishRead", Written.Ok(0))
        calls.set("listState", ListState(null, 0, false, null, null))
        calls.set("saveListState", Written.Ok(Unit))
        calls.set("categoryToCheck", null)
        calls.set("categories", listOf(CategoryEntry("1", "News")))
        calls.set("counts", mapOf(ListType.LIVE to 3))
        runBlocking {
            assertEquals(Written.Ok(Unit), fake.saveCategories(account, ListType.LIVE, emptyList()))
            assertEquals(Written.Ok(SaveCount(1, 0, 0)), fake.saveEntries(account, ListType.LIVE, emptyList()))
            assertEquals(Written.Ok(0), fake.finishRead(account, ListType.LIVE, null, ids))
            assertEquals(ListState(null, 0, false, null, null), fake.listState(account, ListType.LIVE))
            assertEquals(Written.Ok(Unit), fake.saveListState(account, ListType.LIVE, ListState(null, 0, false, null, null)))
            assertNull(fake.categoryToCheck(account, ListType.LIVE, ids))
            assertEquals("News", fake.categories(account, ListType.LIVE).single().name)
            assertEquals(3, fake.counts(account)[ListType.LIVE])
        }
        assertEquals(
            listOf("saveCategories", "saveEntries", "finishRead", "listState", "saveListState", "categoryToCheck",
                "categories", "counts"),
            calls.names(),
        )
        assertNoAnswer("counts") { runBlocking { FakeCatalogStore().counts(account) } }
    }

    @Test
    fun cleanup() {
        val calls = Calls()
        val fake = FakeCleanup(calls)
        calls.set("weekly", Written.Ok(Unit))
        calls.set("freeSpace", false)
        runBlocking {
            assertEquals(Written.Ok(Unit), fake.weekly())
            assertEquals(false, fake.freeSpace())
        }
        assertEquals(listOf("weekly", "freeSpace"), calls.names())
        assertNoAnswer("weekly") { runBlocking { FakeCleanup().weekly() } }
    }

    @Test
    fun guideChoiceStore() {
        val calls = Calls()
        val fake = FakeGuideChoiceStore(calls)
        val titles = setOf(TitleId(1))
        val candidates = mapOf(TitleId(1) to StoredCandidate("file", GuideChannelId(2), false, true))
        val choices = mapOf(TitleId(1) to Choice(GuideChannelId(2), null, null, null))
        calls.set("channelsForGuide", emptyList<Any>())
        calls.set("saveCandidates", Written.Ok(Unit))
        calls.set("candidates", candidates.mapValues { listOf(it.value) })
        calls.set("choices", choices)
        calls.set("saveChoices", Written.Ok(Unit))
        calls.set("filesInUse", setOf("file"))
        calls.set("changed", MutableSharedFlow<Set<TitleId>>())
        runBlocking {
            assertTrue(fake.channelsForGuide(account).isEmpty())
            assertEquals(Written.Ok(Unit), fake.saveCandidates(refresh, titles, candidates))
            assertEquals("file", fake.candidates(account).getValue(TitleId(1)).single().file)
            assertEquals(choices, fake.choices(account))
            assertEquals(Written.Ok(Unit), fake.saveChoices(account, choices))
            assertEquals(setOf("file"), fake.filesInUse(account))
        }
        assertEquals(
            listOf("channelsForGuide", "saveCandidates", "candidates", "choices", "saveChoices", "filesInUse"),
            calls.names(),
        )
        assertNoAnswer("choices") { runBlocking { FakeGuideChoiceStore().choices(account) } }
    }

    @Test
    fun guideStore() {
        val calls = Calls()
        val fake = FakeGuideStore(calls)
        calls.set("beginRefresh", Written.Ok(refresh))
        calls.set("saveGuideChannels", Written.Ok(mapOf("x" to GuideChannelId(1))))
        calls.set("saveShifts", Written.Ok(Unit))
        calls.set("savePrograms", Written.Ok(Unit))
        calls.set("finishRefresh", Written.Ok(Unit))
        calls.set("programs", emptyList<GuideEntry>())
        calls.set("hasPrograms", true)
        calls.set("publicFiles", listOf("key"))
        calls.set("deleteFile", Written.Ok(Unit))
        runBlocking {
            assertEquals(Written.Ok(refresh), fake.beginRefresh("key", account))
            assertEquals(Written.Ok(mapOf("x" to GuideChannelId(1))), fake.saveGuideChannels(refresh, listOf(GuideNames("x", listOf("X")))))
            assertEquals(Written.Ok(Unit), fake.saveShifts(refresh, mapOf(GuideChannelId(1) to null)))
            assertEquals(Written.Ok(Unit), fake.savePrograms(refresh, emptyList<StoredProgram>()))
            assertEquals(Written.Ok(Unit), fake.finishRefresh(refresh))
            assertTrue(fake.programs(GuideChannelId(1), 0L, 1L).isEmpty())
            assertTrue(fake.hasPrograms("key"))
            assertEquals(listOf("key"), fake.publicFiles())
            assertEquals(Written.Ok(Unit), fake.deleteFile("key"))
        }
        assertEquals(
            listOf("beginRefresh", "saveGuideChannels", "saveShifts", "savePrograms", "finishRefresh", "programs",
                "hasPrograms", "publicFiles", "deleteFile"),
            calls.names(),
        )
        assertNoAnswer("hasPrograms") { runBlocking { FakeGuideStore().hasPrograms("key") } }
    }

    @Test
    fun hostStore() {
        val calls = Calls()
        val fake = FakeHostStore(calls)
        calls.set("hosts", flowOf(listOf(StoredHost("h", HostPurpose.STREAM, 1L))))
        calls.set("met", Written.Ok(Unit))
        assertEquals("h", runBlocking { fake.hosts(account).first().single().name })
        assertEquals(Written.Ok(Unit), runBlocking { fake.met(account, "h", HostPurpose.STREAM) })
        assertEquals(listOf("hosts", "met"), calls.names())
        assertNoAnswer("hosts") { FakeHostStore().hosts(account) }
    }

    @Test
    fun jobStore() {
        val calls = Calls()
        val fake = FakeJobStore(calls)
        calls.set("jobs", flowOf(listOf(JobState(step, null, null, 0, null))))
        calls.set("tried", Written.Ok(Unit))
        calls.set("finished", Written.Ok(Unit))
        calls.set("failed", Written.Ok(Unit))
        runBlocking {
            assertEquals(step, fake.jobs(account).first().single().step)
            assertEquals(Written.Ok(Unit), fake.tried(step))
            assertEquals(Written.Ok(Unit), fake.finished(step))
            assertEquals(Written.Ok(Unit), fake.failed(step, SyncProblem.EMPTY))
        }
        assertEquals(listOf("jobs", "tried", "finished", "failed"), calls.names())
        assertNoAnswer("tried") { runBlocking { FakeJobStore().tried(step) } }
    }
}
