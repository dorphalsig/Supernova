package app.suprnova

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.VaultResult
import app.suprnova.core.common.Written
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.storage.SavedFavorite
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.fakeprovider.FakeProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/*
 * What LoginChangeTest on the TV and TabletLoginChangeTest share: the facts in the stores of the app.
 */

/** The password of the provider after it has refused the one of the setup. */
internal const val NEW_PASSWORD = "newpass"

/** The channels and the movies are loaded, and no round runs that could still change the stores. */
internal fun CoreGraph.hasLoaded(): Boolean = syncQueue.status.value.let { status ->
    !status.running && listOf(CatalogPart.CHANNELS, CatalogPart.MOVIES).all { status.parts[it] == PartState.Done }
}

/** Makes [title] a favorite of the owner and returns the stored favorites. */
internal fun CoreGraph.markFavorite(title: TitleId) = runBlocking {
    assertTrue(userStore.addFavorite(ProfileId(1), title) is Written.Ok)
    database.userDao().favorites(1).also { stored -> assertEquals(listOf(title.value), stored.map { it.titleId }) }
}

/** The stored login has the new password, and the favorites are [before]. */
internal fun CoreGraph.assertNewPasswordAndSameFavorites(before: List<SavedFavorite>) = runBlocking {
    assertEquals(VaultResult.Ok(Login(FakeProvider.USER, NEW_PASSWORD)), secretReader.login(AccountId(1)))
    assertEquals(before, database.userDao().favorites(1))
}

/** Whether the provider was asked for the channels, as the load after a saved login does. */
internal fun FakeProvider.wasAskedForChannels(): Boolean = requests.any { it.endsWith("get_live_streams") }
