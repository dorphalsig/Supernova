package app.suprnova.core.testing

/** A clock that a test sets. Classes that need the time take `now: () -> Long` in UTC seconds. */
class FakeClock(var seconds: Long = 0) : () -> Long {
    override fun invoke(): Long = seconds
}
