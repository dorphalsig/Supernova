package app.suprnova.core.parts

/**
 * What a fake returns and what it records. A test sets each answer with [set] before the call. A fake that is called
 * without an answer fails with the name of the function. [made] holds every call in order, with its arguments.
 */
class Calls {
    val made = mutableListOf<Pair<String, List<Any?>>>()
    private val answers = mutableMapOf<String, Any?>()

    fun set(name: String, value: Any?) {
        answers[name] = value
    }

    /** Records a call of a function without a result. */
    fun done(name: String, vararg values: Any?) {
        made += name to values.toList()
    }

    /** Records a call and returns the answer that the test set. */
    @Suppress("UNCHECKED_CAST")
    fun <T> answer(name: String, vararg values: Any?): T {
        made += name to values.toList()
        check(answers.containsKey(name)) { "no answer set for $name" }
        return answers[name] as T
    }

    /** The names of the calls in order. */
    fun names(): List<String> = made.map { it.first }
}
