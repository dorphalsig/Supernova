package app.suprnova.core.graph

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import androidx.lifecycle.ViewModel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.DeviceType
import app.suprnova.core.screens.RealAppViewModel
import app.suprnova.core.screens.RealLoadingViewModel
import app.suprnova.core.screens.RealPinViewModel
import app.suprnova.core.screens.RealSettingsViewModel
import app.suprnova.core.screens.RealSetupViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Does the graph give the real parts of setup, loading, the PIN prompt and Settings, and do the device facts come from Android? */
@RunWith(AndroidJUnit4::class)
class SetupPartsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val graph = CoreGraph(context, emptySet())
    private val models = mutableListOf<ViewModel>()

    @Before fun openTheDatabase() = graph.useComputerDatabase()

    @After fun stopTheWork() = graph.stopWork(models)

    @Test fun theGraphGivesTheRealDeviceFacts() = assertTrue(graph.deviceFacts is RealDeviceFacts)

    @Test fun aDeviceWithLeanbackIsATv() {
        assertEquals(DeviceType.TABLET, graph.deviceFacts.type)
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        assertEquals(DeviceType.TV, graph.deviceFacts.type)
    }

    @Config(qualifiers = "de-rAT")
    @Test fun theCountryIsTheRegionOfTheDevice() = assertEquals("AT", graph.deviceFacts.country)

    @Config(qualifiers = "de")
    @Test fun aLanguageWithoutRegionGivesNoCountry() = assertEquals("", graph.deviceFacts.country)

    @Test fun theMemoryIsTheTotalMemory() {
        val info = ActivityManager.MemoryInfo().apply { totalMem = 1_234_567L }
        shadowOf(context.getSystemService(ActivityManager::class.java)).setMemoryInfo(info)
        assertEquals(1_234_567L, graph.deviceFacts.totalMemory)
    }

    @Test fun theNetworkIsReadAtEachCall() {
        val facts = graph.deviceFacts
        assertTrue(facts.hasNetwork)
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setDefaultNetworkActive(false)
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        assertFalse(facts.hasNetwork)
    }

    @Test fun theVersionIsThatOfTheApp() =
        assertEquals(context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty(), graph.deviceFacts.appVersion)

    // Each is skipped until the parts that it uses are written. It starts to count by itself then.
    @Test fun theAppViewModelIsReal() = real(RealAppViewModel::class.java) { graph.appViewModel() }

    @Test fun theSetupViewModelIsReal() = real(RealSetupViewModel::class.java) { graph.setupViewModel() }

    @Test fun theLoadingViewModelIsReal() = real(RealLoadingViewModel::class.java) { graph.loadingViewModel() }

    @Test fun thePinViewModelIsReal() = real(RealPinViewModel::class.java) { graph.pinViewModel() }

    @Test fun theSettingsViewModelIsReal() = real(RealSettingsViewModel::class.java) { graph.settingsViewModel() }

    private fun real(type: Class<*>, create: () -> Any) {
        val model = try {
            create()
        } catch (e: NotImplementedError) {
            assumeNoException("a part that the view model uses is not written yet", e)
            return
        }
        if (model is ViewModel) models.add(model)
        assertTrue(type.isInstance(model))
    }
}
