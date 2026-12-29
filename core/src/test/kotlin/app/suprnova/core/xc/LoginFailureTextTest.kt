package app.suprnova.core.xc

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.screens.SetupRig
import app.suprnova.core.screens.SetupState
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** What does the login form say when a server refuses the request, and when no server is reached? */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class LoginFailureTextTest : ServersTestBase() {
    @Before fun prepare() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun end() = Dispatchers.resetMain()

    /** The texts below the form and its address after Continue. */
    private fun textsAt(address: String): List<String> {
        val rig = SetupRig()
        rig.calls.set("openForSync", permit)
        val model = rig.model(servers)
        model.setAddress(0, address)
        model.setUsername(login.username)
        model.setPassword(login.password)
        model.submit()
        val form = runBlocking {
            withTimeout(10_000) { model.state.first { it is SetupState.Form && !it.checking } as SetupState.Form }
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        return listOfNotNull(form.message, form.addresses.single().error).map { context.getString(it.id, *it.values.toTypedArray()) }
    }

    @Test
    fun aServerThatAnswersWithAnotherCodeIsNotCalledSilent() {
        for (code in listOf(511, 513)) {
            provider.reset()
            provider.fail(Fault.Status(code), Endpoint.LOGIN)
            assertEquals(
                listOf("The server refused the request (code $code). Check the username and password."), textsAt(provider.address),
            )
        }
    }

    @Test
    fun aFaultOfTheServerDoesNotSendTheUserToTheLogin() {
        for (code in listOf(500, 502, 503, 504)) {
            provider.reset()
            provider.fail(Fault.Status(code), Endpoint.LOGIN)
            assertEquals(listOf("The server has a problem (code $code). Try again later."), textsAt(provider.address))
        }
    }

    @Test
    fun aServerThatIsNotReachedMayBeBlockedByTheNetwork() {
        for (address in listOf(provider.unknownNameAddress, provider.refusedAddress)) {
            assertEquals(listOf("No server answers at this address. Your network or its DNS may block it."), textsAt(address))
        }
    }
}
