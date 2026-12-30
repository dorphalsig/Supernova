package app.suprnova.core.screens

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import app.suprnova.core.log.logFileName
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Does the request for Android's dialog carry the name of the log, and what happens without an app for it? */
@RunWith(AndroidJUnit4::class)
class SaveLogDialogTest {
    @get:Rule val compose = createComposeRule()

    private val opens = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val calls = mutableListOf<String>()
    private val asked = mutableListOf<Any?>()

    private val model = object : SettingsViewModel by FakeViewModels(emptySet()).settingsModel {
        override val saveDialogOpens: SharedFlow<Unit> = opens
        override fun saveLogTo(target: Uri?) { calls += "saveLogTo($target)" }
        override fun saveLogToStorage() { calls += "saveLogToStorage()" }
    }

    /** @param answer what the dialog gives back. null: no app handles it */
    private fun open(answer: (() -> Uri?)?) {
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
                ) {
                    asked += input
                    val file = answer ?: throw ActivityNotFoundException()
                    @Suppress("UNCHECKED_CAST") dispatchResult(requestCode, file() as O)
                }
            }
        }
        compose.setContent { CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) { SaveLogDialog(model) } }
        compose.waitForIdle()
        opens.tryEmit(Unit)
        compose.waitForIdle()
    }

    @Test fun theFileOfTheDialogGoesToTheModel() {
        open { Uri.parse("content://documents/1") }
        assertEquals(listOf("saveLogTo(content://documents/1)"), calls)
        assertTrue("${asked}", Regex("""suprnova-log-\d{4}-\d\d-\d\d-\d{4}\.txt""").matches(asked.single() as String))
    }

    @Test fun withoutAnAppTheLogGoesToTheFolderOfTheApp() {
        open(answer = null)
        assertEquals(listOf("saveLogToStorage()"), calls)
    }

    @Test fun theNameHasTheDateAndTheTime() =
        assertEquals("suprnova-log-2026-12-30-0312.txt", logFileName(LocalDateTime.of(2026, 12, 30, 3, 12)))
}
