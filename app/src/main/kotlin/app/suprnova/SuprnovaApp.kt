package app.suprnova

import android.app.Application
import androidx.work.Configuration

/** Configures WorkManager, whose own initializer the manifest removes. */
open class SuprnovaApp : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
