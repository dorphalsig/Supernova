package app.suprnova

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner

/**
 * Starts the app for the tests. A test that needs fakes adds a subclass of [SuprnovaApp] and returns its name here.
 * The tests that join the real parts use the unchanged [SuprnovaApp].
 */
class SuprnovaTestRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader?, className: String?, context: Context?): Application =
        super.newApplication(cl, className, context)
}
