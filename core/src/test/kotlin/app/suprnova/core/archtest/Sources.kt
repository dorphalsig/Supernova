package app.suprnova.core.archtest

import java.io.File

/** The Kotlin and Java files of one folder of the repository, for example `tv/src/main`. Unit tests run in the folder of `core`. */
internal fun sources(folder: String): List<File> =
    File("..", folder).canonicalFile.walk().filter { it.extension == "kt" || it.extension == "java" }.toList()
        .also { check(it.isNotEmpty()) { "No sources in $folder" } }

/** [source] without comments, with the same lines, and every string literal in it with the place where it begins. */
internal class Code(source: String) {
    /** A literal without its quotes. What `$name` and `${...}` put into it is left out, and `\n` and the like too. */
    class Literal(val start: Int, val text: String)

    val literals = mutableListOf<Literal>()
    private val kept = StringBuilder(source)
    val code: String

    init {
        readCode(source, 0, inTemplate = false)
        code = kept.toString()
    }

    fun line(index: Int) = code.take(index).count { it == '\n' } + 1

    /** Reads from [from] to the end, or inside a template to its closing brace. Returns where it stopped. */
    private fun readCode(source: String, from: Int, inTemplate: Boolean): Int {
        var i = from
        var braces = 0
        while (i < source.length) {
            when {
                source.startsWith("//", i) -> i = blank(i, source.indexOf('\n', i).takeIf { it >= 0 } ?: source.length)
                source.startsWith("/*", i) -> i = blank(i, source.indexOf("*/", i + 2).takeIf { it >= 0 }?.plus(2) ?: source.length)
                source[i] == '"' -> i = readString(source, i)
                source[i] == '\'' -> i = CHAR.matchAt(source, i)?.range?.last?.plus(1) ?: (i + 1)
                inTemplate && source[i] == '}' && braces == 0 -> return i + 1
                else -> {
                    if (source[i] == '{') braces++ else if (source[i] == '}') braces--
                    i++
                }
            }
        }
        return i
    }

    private fun readString(source: String, start: Int): Int {
        val quote = if (source.startsWith("\"\"\"", start)) "\"\"\"" else "\""
        val text = StringBuilder()
        var i = start + quote.length
        while (i < source.length && !source.startsWith(quote, i)) {
            val name = NAME.matchAt(source, i)
            when {
                quote.length == 1 && source[i] == '\\' -> i += if (source.getOrNull(i + 1) == 'u') 6 else 2
                source.startsWith("\${", i) -> i = readCode(source, i + 2, inTemplate = true)
                name != null -> i = name.range.last + 1
                else -> text.append(source[i++])
            }
        }
        literals += Literal(start, text.toString())
        return i + quote.length
    }

    private fun blank(from: Int, to: Int): Int {
        for (i in from until to) if (kept[i] != '\n') kept.setCharAt(i, ' ')
        return to
    }

    private companion object {
        val NAME = Regex("""\$[A-Za-z_]\w*""")
        val CHAR = Regex("""'(\\u[0-9a-fA-F]{4}|\\.|[^'\\\n])'""")
    }
}
