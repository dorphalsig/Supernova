package app.suprnova.tv

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.SetupState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The fakes of the view models give each TV frame its example state, by the frame's name. */
@RunWith(AndroidJUnit4::class)
class ExampleStatesTest {
    // The TV frames of the first table of screens.md, with the side menu 01b.
    private val tvFrames = listOf(
        "01b", "02", "02b", "02c", "02d", "02e", "02f", "02g", "02h", "02i", "02j", "02l", "02m", "02n", "02o", "02p", "02q", "02r",
        "04", "07", "07b", "07c", "07d", "07e", "08", "08b", "08c", "08d", "09b", "09c", "09d", "09e", "09f", "09g", "09h", "12", "15", "15c",
        "15d", "15e", "15f", "15g", "15h", "15i", "15j", "16", "16b", "17m", "17n", "17o", "17p", "17q", "17r", "18", "18b", "22",
    )

    @Test
    fun everyTvFrameHasAnExampleStateWithItsName() {
        assertTrue("missing: " + tvFrames.filterNot { it in ExampleStates.frames }, tvFrames.all { it in ExampleStates.frames })
    }

    @Test
    fun anExampleStateSetsTheFakeOfItsScreen() {
        val models = FakeViewModels()
        ExampleStates.frames.getValue("15").setUp(models)
        assertTrue(models.setupModel.state.value is SetupState.Form)
    }

    @Test
    fun aFakeRecordsTheCallsOfTheScreen() {
        val models = FakeViewModels()
        ExampleStates.frames.getValue("02").setUp(models)
        models.liveTvModel.leave()
        assertEquals(listOf("leave()"), models.liveTvModel.calls)
    }
}
