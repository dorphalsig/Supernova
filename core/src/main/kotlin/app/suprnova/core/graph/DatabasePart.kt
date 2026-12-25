package app.suprnova.core.graph

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.suprnova.core.storage.AppDatabase
import app.suprnova.core.storage.DamageCheckingDriver

internal fun databasePart(graph: CoreGraph): AppDatabase = AppDatabase.open(graph.context, DamageCheckingDriver(BundledSQLiteDriver()))
