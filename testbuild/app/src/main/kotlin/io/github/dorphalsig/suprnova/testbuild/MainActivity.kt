package io.github.dorphalsig.suprnova.testbuild

import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.util.Log
import android.text.InputType
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import probe.Account
import probe.CatalogDb
import probe.CatalogTest
import probe.GuideTest
import probe.Kind
import probe.LogoTest
import probe.ParallelTest
import probe.Report
import probe.SearchTest
import probe.Xc
import probe.errorCode
import probe.httpClient
import probe.readList
import java.io.File
import timber.log.Timber

private enum class Step { DEVICE, CATALOG, PARALLEL, STREAMS, SCREEN, SEARCH, PICTURES, GUIDE }

/** Plain screens made for a remote control. This is a measuring tool, not the app. */
class MainActivity : ComponentActivity() {
    private val scope: CoroutineScope = MainScope()
    private var job: Job? = null
    private var server: ReportServer? = null
    private var listening = false
    private var providerGuide = true
    private var database = "catalog.db"
    private val store by lazy { LoginStore(this) }
    private val report = Report()
    private val http by lazy { httpClient() }
    private val heard = LinkedHashMap<String, Heard>()
    private val reportFile by lazy { File(filesDir, "report.txt") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Info messages are sparse and always written. Debug messages only in a debug build.
        if (Timber.treeCount == 0) Timber.plant(Logs(if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) Log.DEBUG else Log.INFO))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (job?.isActive == true) job?.cancel() else if (server != null || listening) menu() else finish()
            }
        })
        if (store.load() == null) setup() else menu()
        // A debug build can be told to run some steps only: am start ... --es steps PICTURES,GUIDE_PUBLIC
        val asked = intent.getStringExtra("steps")
        if (asked != null && applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            providerGuide = "GUIDE_PUBLIC" !in asked
            // Debug builds can load into a second database, so that the stored catalog stays.
            if (intent.getStringExtra("db") == "scratch") database = "scratch.db"
            run(Step.entries.filter { it.name in asked || it == Step.GUIDE && "GUIDE_PUBLIC" in asked })
        }
    }

    override fun onDestroy() {
        server?.close()
        scope.cancel()
        super.onDestroy()
    }

    // Screens

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun column(vararg views: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(48), dp(27), dp(48), dp(27))
        views.forEach { addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
    }

    private fun show(view: View) {
        server?.close()
        server = null
        listening = false
        setContentView(ScrollView(this).apply { addView(view) })
    }

    private fun text(value: String, size: Float = 18f) = TextView(this).apply {
        text = value
        textSize = size
        setPadding(0, dp(6), 0, dp(6))
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        gravity = Gravity.CENTER
        setOnClickListener { action() }
    }

    private fun field(hint: String, type: Int) = EditText(this).apply {
        this.hint = hint
        inputType = type
        setSingleLine()
    }

    private fun setup() {
        val address = field("Server address, for example http://example.com:8080", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val user = field("User name", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        val password = field("Password", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val message = text("")
        show(
            column(
                text("Suprnova Test", 28f),
                text("Type the login of your provider. It stays on this device and is not part of the report."),
                address, user, password,
                button("Save") {
                    try {
                        val account = Account(address.text.toString(), user.text.toString().trim(), password.text.toString().trim())
                        require(account.user.isNotEmpty() && account.password.isNotEmpty()) { "Type the user name and the password." }
                        store.save(account)
                        menu()
                    } catch (e: IllegalArgumentException) {
                        message.text = e.message
                    }
                },
                message,
            ),
        )
        address.requestFocus()
    }

    private fun menu(note: String = "") {
        val all = button("Run everything (about 35 minutes)") { run(Step.entries) }
        show(
            column(
                text("Suprnova Test", 28f),
                button("Live check: three channels only (under a minute)") { liveCheck() },
                text("Do not watch on this login while the test runs. Press Back to stop a test.$note"),
                all,
                button("Only device and catalog") { run(listOf(Step.DEVICE, Step.CATALOG, Step.PARALLEL)) },
                button("Only streams (needs the catalog)") { run(listOf(Step.DEVICE, Step.STREAMS)) },
                button("Only screen speed, search, pictures and guide (needs the catalog)") {
                    run(listOf(Step.SCREEN, Step.SEARCH, Step.PICTURES, Step.GUIDE))
                },
                button("Listen test: which channels have sound (after streams)") { listen() },
                button("Show the report") { showReport() },
                button("Delete the login from this device") {
                    store.delete()
                    setup()
                },
            ),
        )
        all.requestFocus()
    }

    /** Plays only the three live channels of [LiveCheck], without loading or storing the catalog. */
    private fun liveCheck() {
        val account = store.load() ?: return setup()
        val status = text("Signing in", 20f)
        val buttons = LinearLayout(this)
        val surface = SurfaceView(this)
        val screen = column(status, buttons)
        screen.addView(surface, LinearLayout.LayoutParams(dp(640), dp(360)))
        show(screen)
        listening = true
        val streams = Streams(this, http, surface, account.base)
        val work = File(cacheDir, "work").apply { mkdirs() }
        val check = scope.launch {
            try {
                LiveCheck(Xc(account, http, work), streams) { status.text = it }.run { label, action ->
                    buttons.addView(button(label, action))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status.text = "Live check failed: ${errorCode(e)}"
                Timber.tag("SuprnovaLive").i("failed: %s", errorCode(e))
            }
        }
        // Leaving the screen ends the check and closes the stream.
        screen.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                check.cancel()
                streams.close()
                work.deleteRecursively()
            }
        })
    }

    private fun showReport() {
        val text = report.render().takeIf { it.lines().size > 2 } ?: reportFile.takeIf { it.exists() }?.readText() ?: "No report yet. Run a test first."
        val saved = saveToDownloads(this, text)
        val serving = ReportServer { text }
        val back = button("Back to the menu") { menu() }
        show(
            column(
                text("Report", 28f),
                text(
                    (serving.address?.let { "On a phone or computer in the same network, open  $it  in a browser. Keep this screen open meanwhile." }
                        ?: "This device has no address in a home network.") +
                        if (saved) "\nA copy is also in the Downloads folder of this device." else "",
                    20f,
                ),
                back,
                text(text, 13f).apply { isFocusable = true },
            ),
        )
        server = serving
        back.requestFocus()
    }

    // Running

    private class Running(val status: TextView, val surface: SurfaceView, val screen: LinearLayout)

    private fun runningScreen(): Running {
        val status = text("Starting", 20f)
        val surface = SurfaceView(this)
        val screen = column(status, text("Press Back to stop."))
        screen.addView(surface, LinearLayout.LayoutParams(dp(640), dp(360)))
        show(screen)
        return Running(status, surface, screen)
    }

    private fun run(steps: List<Step>) {
        val account = store.load() ?: return setup()
        account.hideIn(report)
        var screen = runningScreen()
        val work = File(cacheDir, "work").apply { mkdirs() }
        val started = System.currentTimeMillis()
        job = scope.launch {
            val running = this.coroutineContext[Job]!!
            val progress: (String) -> Unit = { message ->
                if (!running.isActive) throw CancellationException()
                runOnUiThread { screen.status.text = message }
            }
            val db = CatalogDb(File(filesDir, database).path)
            val xc = Xc(account, http, work)
            var note = " The report is ready."
            try {
                for (step in steps) {
                    MemoryWatch(applicationContext).use { memory ->
                        try {
                            when (step) {
                                Step.DEVICE -> {
                                    deviceReport(applicationContext, report)
                                    runInterruptible(Dispatchers.IO) { accountReport(xc) }
                                }
                                Step.CATALOG -> runInterruptible(Dispatchers.IO) { CatalogTest(xc, db, report, filesDir, progress).run() }
                                Step.PARALLEL -> runInterruptible(Dispatchers.IO) {
                                    val log = Timber.tag("SuprnovaLoad")
                                    ParallelTest(xc, db, report, progress, info = { log.i(it) }, debug = { log.d(it) }).run()
                                }
                                Step.STREAMS -> {
                                    screen = runningScreen()
                                    Streams(this@MainActivity, http, screen.surface, account.base).use { streams ->
                                        val test = StreamTest(xc, db, streams, report, progress)
                                        test.run()
                                        heard.putAll(test.heard)
                                    }
                                }
                                Step.SCREEN -> {
                                    screenTest(account, db, work)
                                    screen = runningScreen()
                                }
                                Step.SEARCH -> runInterruptible(Dispatchers.IO) { SearchTest(db, report, progress).run() }
                                Step.PICTURES -> runInterruptible(Dispatchers.IO) { LogoTest(account, http, db, report, progress).run() }
                                Step.GUIDE -> runInterruptible(Dispatchers.IO) { GuideTest(account, http, db, report, work, progress, providerGuide = providerGuide).run() }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            report.add("Failures", "${step.name.lowercase()} stopped: ${errorCode(e)}")
                        }
                        memory.close()
                        report.add("Memory", "${step.name.lowercase()}: ${memory.summary()}")
                    }
                    reportFile.writeText(report.render())
                }
                report.add("Run", "${steps.joinToString { it.name.lowercase() }} took ${(System.currentTimeMillis() - started) / 60000} minutes")
            } catch (e: CancellationException) {
                report.add("Run", "stopped by the user during ${screen.status.text}")
                note = " The test was stopped. The report holds what was measured."
            } finally {
                db.close()
                work.deleteRecursively()
                reportFile.writeText(report.render())
            }
            menu(note)
        }
    }

    private fun accountReport(xc: Xc) {
        report.start("Account")
        try {
            val (fetch, login) = xc.login()
            report.add("Account", "login answer in ${fetch.totalMs} ms, accepted ${login.auth}, status ${login.status}")
            report.add("Account", "max connections ${login.maxConnections}, active now ${login.activeCons}, formats ${login.formats}")
        } catch (e: Exception) {
            report.add("Account", "login failed: ${errorCode(e)}")
        }
        if (!xc.account.base.isHttps) {
            val https = xc.account.base.newBuilder().scheme("https").build()
            val secure = Account(https.toString(), xc.account.user, xc.account.password)
            val result = runCatching { Xc(secure, http, cacheDir).login().second.auth }.fold({ "works ($it)" }, ::errorCode)
            report.add("Account", "the same address over https: $result")
        }
    }

    /** Scrolls rows of cards, first alone and then while the channel list is stored again, as during a first load. */
    private suspend fun screenTest(account: Account, db: CatalogDb, work: File) {
        val names = db.sample(Kind.LIVE, 600).map { it.name }
        report.start("Screen")
        if (names.isEmpty()) {
            report.add("Screen", "No catalog is stored. Run the catalog test first.")
            return
        }
        setContent { Rails(names, rememberLazyListState()) }
        delay(2000)
        FrameWatch(this).use {
            delay(15_000)
            it.finish(report, "scrolling")
        }
        val file = File(work, "screen.json")
        try {
            runInterruptible(Dispatchers.IO) { Xc(account, http, work).fetch("screen.json", "action" to Kind.LIVE.list) }
            FrameWatch(this).use { watch ->
                val start = System.nanoTime()
                runInterruptible(Dispatchers.IO) {
                    CatalogDb(File(work, "screen.db").path).use { other ->
                        other.Writer().use { writer -> readList(file, Kind.LIVE) { writer.add(it) } }
                    }
                }
                watch.finish(report, "scrolling while the channel list is stored (${probe.millisSince(start)} ms)")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report.add("Screen", "scrolling during a load failed: ${errorCode(e)}")
        }
    }

    // Listen test

    private fun listen() {
        val account = store.load() ?: return setup()
        account.hideIn(report)
        if (heard.isEmpty()) return menu("\nRun the streams test first, then the listen test, without closing the app.")
        report.start("Listen test")
        val items = heard.values.toList()
        val screen = runningScreen()
        val streams = Streams(this, http, screen.surface, account.base)
        fun next(i: Int) {
            screen.screen.removeViews(3, screen.screen.childCount - 3)
            if (i == items.size) {
                streams.close()
                reportFile.writeText(report.render())
                return menu(" The listen test is done.")
            }
            val item = items[i]
            screen.status.text = "Sound format ${i + 1} of ${items.size}: ${item.format}. Do you hear sound?"
            streams.stop()
            streams.open(account.stream(item.kind, item.id, item.extension))
            fun answer(value: String) {
                report.add("Listen test", "${item.format}: $value; ${streams.current.line()}")
                next(i + 1)
            }
            val yes = button("Yes, I hear sound") { answer("sound") }
            screen.screen.addView(yes)
            screen.screen.addView(button("No sound") { answer("NO SOUND") })
            screen.screen.addView(button("Cannot tell (no picture or silent scene)") { answer("cannot tell") })
            yes.requestFocus()
        }
        // Leaving the screen closes the stream.
        screen.status.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) = streams.close()
        })
        listening = true
        next(0)
    }
}

/** Writes to Android's log from the given level up. Messages never hold a login or an address. */
private class Logs(private val level: Int) : Timber.DebugTree() {
    override fun isLoggable(tag: String?, priority: Int) = priority >= level
}
