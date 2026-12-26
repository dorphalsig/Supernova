package app.suprnova

import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TmpTest : TvAppTest() {
    private fun log(what: String) {
        var s = ""
        activity!!.onActivity { a ->
            fun roots(v: View): List<ViewRootForTest> = listOfNotNull(v as? ViewRootForTest) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { roots(g.getChildAt(it)) } } ?: emptyList())
            fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
            s = roots(a.window.decorView).joinToString { r ->
                "compose=" + all(r.semanticsOwner.unmergedRootSemanticsNode).filter { it.config.getOrNull(SemanticsProperties.Focused) == true }.map { it.config.getOrNull(SemanticsProperties.TestTag) } + " view=" + r.view.isFocused
            } + " current=" + a.window.currentFocus?.javaClass?.simpleName + " touch=" + a.window.decorView.isInTouchMode
        }
        Log.i("TestResult", "TMP $what: $s; access=" + nodes().filter { it.isFocused }.map { it.texts() })
    }

    private fun key(name: String, code: Int) {
        press(code)
        log("$name at once"); Thread.sleep(300); log("$name 300"); Thread.sleep(2000); log("$name 2300")
    }

    @Test
    fun look() {
        start(); setUp(); log("list")
        key("left", KeyEvent.KEYCODE_DPAD_LEFT)
        repeat(3) { key("up", KeyEvent.KEYCODE_DPAD_UP) }
        repeat(3) { key("down", KeyEvent.KEYCODE_DPAD_DOWN) }
        key("left", KeyEvent.KEYCODE_DPAD_LEFT)
        key("right", KeyEvent.KEYCODE_DPAD_RIGHT)
        key("ok", KeyEvent.KEYCODE_DPAD_CENTER)
    }
}
