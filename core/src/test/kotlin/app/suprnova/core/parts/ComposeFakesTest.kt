package app.suprnova.core.parts

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.LogoSource
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The fakes that draw: each one shows what the test gives it, and records the call. */
@RunWith(AndroidJUnit4::class)
class ComposeFakesTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun videoArea() {
        val calls = Calls()
        val fake = FakeVideoArea(calls)
        compose.setContent { fake.Show(Modifier) }
        assertEquals(listOf("Show"), calls.names())
    }

    @Test
    fun channelLogo() {
        val calls = Calls()
        val fake = FakeChannelLogo(calls)
        val source = LogoSource(AccountId(1), null, null, "NB")
        compose.setContent { fake.Show(source, Modifier) }
        assertEquals(listOf("Show"), calls.names())
        assertEquals(source, calls.made[0].second[0])
    }
}
