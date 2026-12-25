package app.suprnova.tablet

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.SetupState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The fakes of the view models give each tablet frame its example state, by the frame's name. */
@RunWith(AndroidJUnit4::class)
class ExampleStatesTest {
    // The tablet frames of the first table of screens.md, the upright ones included.
    private val tabletFrames = listOf(
        "T1", "P1", "T1b", "T1c", "T1d", "T1e", "T1f", "T1g", "T1h", "T1i", "P5", "P5b", "T19",
        "T5", "T6", "T7", "T13", "T13b", "T13c", "T13d", "T13e", "T13f", "T13g", "T14", "T14b",
        "T15", "T15b", "T15c", "T16", "T16b", "T16c", "T16d", "T17", "T17b",
        "T18", "T18b", "T18c", "T18d", "T18e", "T20", "T20b", "T20c", "T20d", "T20e", "T20f",
        "P4", "P4b", "P4c", "P4d", "P4e", "P4f", "P4g",
    )

    @Test
    fun everyTabletFrameHasAnExampleStateWithItsName() {
        assertTrue("missing: " + tabletFrames.filterNot { it in ExampleStates.frames }, tabletFrames.all { it in ExampleStates.frames })
    }

    @Test
    fun anExampleStateSetsTheFakeOfItsScreen() {
        val models = FakeViewModels()
        ExampleStates.frames.getValue("T13").setUp(models)
        assertTrue(models.setupModel.state.value is SetupState.Form)
    }

    @Test
    fun aFakeRecordsTheCallsOfTheScreen() {
        val models = FakeViewModels()
        ExampleStates.frames.getValue("T1").setUp(models)
        models.liveTvModel.leave()
        assertEquals(listOf("leave()"), models.liveTvModel.calls)
    }
}
