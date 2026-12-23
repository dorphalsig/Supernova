package io.github.dorphalsig.suprnova.testbuild

import android.app.Activity
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import probe.Report

/** Rows of cards that scroll by themselves, to see whether Compose for TV stays smooth (QA-8). */
@Composable
fun Rails(names: List<String>, state: LazyListState) {
    // Always 30 rows of 20 cards, so that there is something to scroll with a small list too.
    val rows = List(30) { r -> List(20) { i -> names[(r * 20 + i) % names.size] } }
    LaunchedEffect(Unit) {
        var row = 0
        while (rows.isNotEmpty()) {
            row = (row + 1) % rows.size
            state.animateScrollToItem(row)
            delay(150)
        }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items(rows.size) { r ->
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 24.dp)) {
                items(rows[r].size) { i ->
                    Card(onClick = {}) {
                        Box(Modifier.size(160.dp, 100.dp).padding(8.dp)) { Text(rows[r][i], maxLines = 3) }
                    }
                }
            }
        }
    }
}

/** Times of the frames that the window draws. */
class FrameWatch(private val activity: Activity) : AutoCloseable {
    private var closed = false
    private val times = ArrayList<Long>()
    private val thread = HandlerThread("frames").apply { start() }
    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        synchronized(times) { times.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000) }
    }

    init {
        activity.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
    }

    /** Stops watching. Also runs when the test is stopped. */
    override fun close() {
        if (closed) return
        closed = true
        activity.window.removeOnFrameMetricsAvailableListener(listener)
        thread.quitSafely()
    }

    fun finish(report: Report, label: String) {
        close()
        val s = synchronized(times) { times.sorted() }
        if (s.isEmpty()) {
            report.add("Screen", "$label: no frames measured")
            return
        }
        report.add(
            "Screen",
            "$label: ${s.size} frames, median ${s[s.size / 2]} ms, 90% under ${s[s.size * 9 / 10]} ms, 99% under ${s[s.size * 99 / 100]} ms, " +
                "slower than 50 ms: ${s.count { it > 50 }}",
        )
    }
}
