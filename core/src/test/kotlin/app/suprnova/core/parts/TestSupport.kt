package app.suprnova.core.parts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows

/** A fake that has no answer set fails with the name of the function that was called. */
fun assertNoAnswer(name: String, call: () -> Unit) {
    val error = assertThrows(IllegalStateException::class.java) { call() }
    assertEquals("no answer set for $name", error.message)
}
