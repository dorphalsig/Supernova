package app.suprnova.core.parts

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.GuideNames
import app.suprnova.core.common.ListType
import app.suprnova.core.common.Login
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProgramType
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Topic
import app.suprnova.core.common.TitleId
import app.suprnova.core.guide.Candidate
import app.suprnova.core.guide.ChannelForGuide
import app.suprnova.core.guide.Choice
import app.suprnova.core.guide.ClockGroup
import app.suprnova.core.guide.GuideFileFacts
import app.suprnova.core.guide.Match
import app.suprnova.core.guide.TypedProgram
import app.suprnova.core.graph.AppParts
import app.suprnova.core.profiles.Filter
import app.suprnova.core.publicfiles.FileResult
import app.suprnova.core.publicfiles.GuideReadResult
import app.suprnova.core.publicfiles.GuideSource
import app.suprnova.core.storage.DueStep
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.StepResult
import app.suprnova.core.sync.SyncQueue
import app.suprnova.core.sync.WantedStep
import app.suprnova.core.xc.ListResult
import app.suprnova.core.xc.ListSummary
import app.suprnova.core.xc.LoginCheck
import app.suprnova.core.xc.LoginSource
import app.suprnova.core.xc.Marks
import app.suprnova.core.xc.Ready
import app.suprnova.core.xc.Servers
import app.suprnova.core.screens.ViewModels
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/** Fakes of the XC, public file, sync and guide interfaces. */
class XcSyncGuideFakesTest {
    private val account = AccountId(1)
    private val server = ServerAddress(ServerNumber(1), "https://server.example.test")
    private val step = DueStep(account, SyncStep.CHANNELS)

    @Test
    fun addresses() {
        val calls = Calls()
        val fake = FakeAddresses(calls)
        calls.set("marks", Marks { "https://$it" })
        calls.set("toRequest", null)
        runBlocking {
            assertEquals("https://server.example.test", fake.marks(account).of("server.example.test"))
            assertNull(fake.toRequest(account, "server.example.test"))
        }
        assertEquals(listOf("marks", "toRequest"), calls.names())
        assertNoAnswer("marks") { runBlocking { FakeAddresses().marks(account) } }
    }

    @Test
    fun servers() {
        val calls = Calls()
        val fake = FakeServers(calls)
        val permit = FakePermit()
        calls.set("check", LoginCheck.WrongLogin)
        calls.set("checkNew", LoginCheck.NoAnswer)
        calls.set("checkTyped", LoginCheck.TooManyRequests)
        calls.set("ready", Ready.Stop(LoginCheck.NoAnswer))
        calls.set("inUse", server)
        runBlocking {
            assertEquals(LoginCheck.WrongLogin, fake.check(permit, account, Servers.From.FIRST))
            assertEquals(LoginCheck.NoAnswer, fake.checkNew(permit, "server.example.test", LoginSource.Typed(Login("u", "p"))))
            assertEquals(LoginCheck.TooManyRequests, fake.checkTyped(permit, account, Login("u", "p")))
            assertEquals(Ready.Stop(LoginCheck.NoAnswer), fake.ready(permit, account, null))
            assertEquals(server, fake.inUse(account))
        }
        fake.noAnswer(account, server, true)
        fake.changed(account)
        assertEquals(listOf("check", "checkNew", "checkTyped", "ready", "inUse", "noAnswer", "changed"), calls.names())
        assertNoAnswer("check") { runBlocking { FakeServers().check(permit, account, Servers.From.IN_USE) } }
    }

    @Test
    fun serverMemory() {
        val calls = Calls()
        val fake = FakeServerMemory(calls)
        calls.set("servers", listOf(server))
        calls.set("lastWorked", ServerNumber(1))
        runBlocking {
            assertEquals(listOf(server), fake.servers(account))
            assertEquals(ServerNumber(1), fake.lastWorked(account))
            fake.worked(account, ServerNumber(1))
        }
        assertEquals(listOf("servers", "lastWorked", "worked"), calls.names())
        assertNoAnswer("servers") { runBlocking { FakeServerMemory().servers(account) } }
    }

    @Test
    fun xcApi() {
        val calls = Calls()
        val fake = FakeXcApi(calls)
        val permit = FakePermit()
        val onBatch: suspend (List<ProviderEntry>) -> Unit = {}
        calls.set("categories", ListResult.Failed(SyncProblem.NO_ANSWER))
        calls.set("categoriesAt", ListResult.Failed(SyncProblem.WRONG_LOGIN))
        calls.set("readList", ListResult.Complete(ListSummary(0, 0, false, longArrayOf())))
        calls.set("guideFile", ListResult.Complete(Unit))
        calls.set("shortGuide", ListResult.Complete(emptyList<GuideEntry>()))
        calls.set("liveAddress", null)
        calls.set("movieAddress", null)
        runBlocking {
            assertEquals(ListResult.Failed(SyncProblem.NO_ANSWER), fake.categories(permit, account, ListType.LIVE))
            assertEquals(ListResult.Failed(SyncProblem.WRONG_LOGIN), fake.categoriesAt(permit, "a", LoginSource.Saved(account), ListType.LIVE))
            assertEquals(0, (fake.readList(permit, account, ListType.LIVE, null, onBatch = onBatch) as ListResult.Complete).value.delivered)
            assertEquals(ListResult.Complete(Unit), fake.guideFile(permit, account, File("guide.xml")))
            assertTrue((fake.shortGuide(permit, account, 1L, 2) as ListResult.Complete).value.isEmpty())
            assertNull(fake.liveAddress(account, 1L, server, StreamFormat.TS))
            assertNull(fake.movieAddress(account, 1L, server, "mkv"))
        }
        assertEquals(listOf("categories", "categoriesAt", "readList", "guideFile", "shortGuide", "liveAddress", "movieAddress"), calls.names())
        assertNoAnswer("guideFile") { runBlocking { FakeXcApi().guideFile(permit, account, File("g")) } }
    }

    @Test
    fun publicFiles() {
        val calls = Calls()
        val fake = FakePublicFiles(calls)
        calls.set("download", FileResult.Saved)
        calls.set("channelReference", ChannelReference.EMPTY)
        calls.set("guideSources", emptyList<app.suprnova.core.publicfiles.GuideSource>())
        runBlocking {
            assertEquals(FileResult.Saved, fake.download("https://guide.example.test/a.xml", File("a.xml")))
            assertSame(ChannelReference.EMPTY, fake.channelReference(File(".")))
            assertTrue(fake.guideSources().isEmpty())
        }
        assertEquals(listOf("download", "channelReference", "guideSources"), calls.names())
        assertNoAnswer("download") { runBlocking { FakePublicFiles().download("a", File("a")) } }
    }

    @Test
    fun xmltvReader() {
        val calls = Calls()
        val fake = FakeXmltvReader(calls)
        calls.set("read", GuideReadResult(true, 0, 0))
        val onChannels: suspend (List<GuideNames>) -> Unit = {}
        val onProgram: suspend (GuideEntry) -> Unit = {}
        runBlocking { assertTrue(fake.read(File("guide.xml"), onChannels, onProgram).complete) }
        assertEquals(listOf("read"), calls.names())
        assertNoAnswer("read") { runBlocking { FakeXmltvReader().read(File("g"), onChannels, onProgram) } }
    }

    @Test
    fun dailyWork() {
        val calls = Calls()
        val fake = FakeDailyWork(calls)
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? = null
        }
        calls.set("factory", factory)
        assertSame(factory, fake.factory)
        fake.schedule()
        assertEquals(listOf("factory", "schedule"), calls.names())
        assertNoAnswer("factory") { FakeDailyWork().factory }
    }

    @Test
    fun shortGuide() {
        val calls = Calls()
        val filter = Filter(ProfileId(1), false, false, null)
        runBlocking { FakeShortGuide(calls).load(filter, account, listOf(TitleId(1))) }
        assertEquals(listOf("load"), calls.names())
        assertEquals(listOf(TitleId(1)), calls.made[0].second[2])
    }

    @Test
    fun syncQueue() {
        val calls = Calls()
        val fake = FakeSyncQueue(calls)
        calls.set("round", true)
        calls.set("status", MutableStateFlow(CatalogStatus(emptyMap(), false, null, null, false)))
        fake.start(account, SyncQueue.Reason.FIRST_LOAD)
        fake.retry(account, CatalogPart.CHANNELS)
        runBlocking { assertTrue(fake.round(account, SyncQueue.Reason.MANUAL)) }
        assertFalse(fake.status.value.running)
        assertEquals(listOf("start", "retry", "round", "status"), calls.names())
        assertNoAnswer("round") { runBlocking { FakeSyncQueue().round(account, SyncQueue.Reason.TIMER) } }
    }

    @Test
    fun stepRunner() {
        val calls = Calls()
        val fake = FakeStepRunner(calls)
        calls.set("steps", setOf(SyncStep.CHANNELS))
        calls.set("wanted", listOf(WantedStep(step, 24)))
        calls.set("run", StepResult.Done)
        runBlocking {
            assertEquals(setOf(SyncStep.CHANNELS), fake.steps)
            assertEquals(24, fake.wanted(account).single().everyHours)
            assertEquals(StepResult.Done, fake.run(step) { })
        }
        assertEquals(listOf("steps", "wanted", "run"), calls.names())
        assertNoAnswer("wanted") { runBlocking { FakeStepRunner().wanted(account) } }
    }

    @Test
    fun guideRules() {
        val calls = Calls()
        val fake = FakeGuideRules(calls)
        val matcher = FakeGuideMatcher()
        val placeholders = FakePlaceholders()
        val channel = ChannelForGuide(TitleId(1), "News", "News", "News", Topic.NEWS, "DE", null, null)
        val file = GuideFileFacts(true, listOf("DE"), "", "")
        calls.set("matcher", matcher)
        calls.set("inventedCopies", emptySet<String>())
        calls.set("platform", null)
        calls.set("clearlyDiffer", false)
        calls.set("sameSchedule", true)
        calls.set("agreement", null)
        calls.set("fillerIds", emptySet<String>())
        calls.set("clockGroup", ClockGroup.OTHER)
        calls.set("learnShifts", emptyMap<ClockGroup, Int?>())
        calls.set("placeholders", placeholders)
        calls.set("usableHours", 0.0)
        calls.set("choose", Choice(null, null, null, null))
        calls.set("type", TypedProgram(ProgramType.UNKNOWN, false, null, false))
        assertSame(matcher, fake.matcher(file, emptyList()))
        assertTrue(fake.inventedCopies(emptyMap()).isEmpty())
        assertNull(fake.platform(channel, emptyList()))
        assertFalse(fake.clearlyDiffer(emptyList(), emptyList()))
        assertTrue(fake.sameSchedule(emptyList(), emptyList(), 0L))
        assertNull(fake.agreement(emptyList(), emptyList(), 0L, 1))
        assertTrue(fake.fillerIds(listOf(channel)).isEmpty())
        assertEquals(ClockGroup.OTHER, fake.clockGroup(emptyList()))
        assertTrue(fake.learnShifts(emptyList()).isEmpty())
        assertSame(placeholders, fake.placeholders(emptyMap()))
        assertEquals(0.0, fake.usableHours(emptyList(), 0L, emptyList()), 0.0)
        assertEquals(Choice(null, null, null, null), fake.choose(null, null, emptyList<Candidate>()) { _, _ -> null })
        assertFalse(fake.type(GuideEntryFixture.entry, emptyList()).isMatch)
        assertEquals(
            listOf("matcher", "inventedCopies", "platform", "clearlyDiffer", "sameSchedule", "agreement", "fillerIds",
                "clockGroup", "learnShifts", "placeholders", "usableHours", "choose", "type"),
            calls.names(),
        )
        assertNoAnswer("platform") { FakeGuideRules().platform(channel, emptyList()) }
    }

    @Test
    fun guideRulesMaker() {
        val calls = Calls()
        val rules = FakeGuideRules()
        calls.set("make", rules)
        assertSame(rules, FakeGuideRulesMaker(calls).make(ChannelReference.EMPTY))
        assertEquals(listOf("make"), calls.names())
        assertNoAnswer("make") { FakeGuideRulesMaker().make(ChannelReference.EMPTY) }
    }

    @Test
    fun placeholders() {
        val calls = Calls()
        val fake = FakePlaceholders(calls)
        calls.set("isPlaceholder", true)
        fake.seen(GuideEntryFixture.entry)
        assertTrue(fake.isPlaceholder(GuideEntryFixture.entry))
        assertEquals(listOf("seen", "isPlaceholder"), calls.names())
        assertNoAnswer("isPlaceholder") { FakePlaceholders().isPlaceholder(GuideEntryFixture.entry) }
    }

    @Test
    fun guideMatcher() {
        val calls = Calls()
        val channel = ChannelForGuide(TitleId(1), "News", "News", "News", Topic.NEWS, "DE", null, null)
        calls.set("find", Match.None)
        assertEquals(Match.None, FakeGuideMatcher(calls).find(channel))
        assertEquals(listOf("find"), calls.names())
        assertNoAnswer("find") { FakeGuideMatcher().find(channel) }
    }

    @Test
    fun appParts() {
        val calls = Calls()
        val viewModels = Proxy.newProxyInstance(
            app.suprnova.core.screens.ViewModels::class.java.classLoader,
            arrayOf(app.suprnova.core.screens.ViewModels::class.java),
        ) { _, _, _ -> null } as app.suprnova.core.screens.ViewModels
        val leaving = FakeLeaving()
        val dailyWork = FakeDailyWork()
        val videoArea = FakeVideoArea()
        val channelLogo = FakeChannelLogo()
        calls.set("viewModels", viewModels)
        calls.set("leaving", leaving)
        calls.set("dailyWork", dailyWork)
        calls.set("videoArea", videoArea)
        calls.set("channelLogo", channelLogo)
        val fake: AppParts = FakeAppParts(calls)
        assertSame(viewModels, fake.viewModels)
        assertSame(leaving, fake.leaving)
        assertSame(dailyWork, fake.dailyWork)
        assertSame(videoArea, fake.videoArea)
        assertSame(channelLogo, fake.channelLogo)
        assertEquals(listOf("viewModels", "leaving", "dailyWork", "videoArea", "channelLogo"), calls.names())
        assertNoAnswer("leaving") { FakeAppParts().leaving }
    }
}

/** One entry for the tests of the guide rules. */
private object GuideEntryFixture {
    val entry = app.suprnova.core.common.GuideEntry("x", 0L, 1L, "t", "d", emptyList(), emptyList(), null, null)
}
