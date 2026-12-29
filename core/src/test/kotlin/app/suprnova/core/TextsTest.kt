package app.suprnova.core

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.Node

/** The rules for `strings.xml`: names, double texts and numbers. */
class TextsTest {
    private class Text(val name: String, val value: String, val hasReason: Boolean)

    private val blocks = listOf("common", "setup", "loading", "home", "movies", "movie", "live", "schedule", "player", "pin", "settings")

    private val texts: List<Text> = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/res/values/strings.xml")).documentElement.let { root ->
            val result = mutableListOf<Text>()
            var comment = false
            for (i in 0 until root.childNodes.length) {
                val node = root.childNodes.item(i)
                if (node.nodeType == Node.COMMENT_NODE) comment = true
                if (node !is Element) continue
                val name = node.getAttribute("name")
                if (node.tagName == "plurals") {
                    val items = node.getElementsByTagName("item")
                    for (j in 0 until items.length) {
                        val item = items.item(j) as Element
                        result += Text("$name/${item.getAttribute("quantity")}", item.textContent, comment)
                    }
                } else {
                    result += Text(name, node.textContent, comment)
                }
                comment = false
            }
            result
        }

    @Test
    fun eachNameBeginsWithItsScreen() {
        val wrong = texts.map { it.name }.filter { it != "app_name" && it.substringBefore('_') !in blocks }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun aTextThatTwoNamesShareHasAReason() {
        val wrong = texts.groupBy { it.value }.values
            .map { same -> same.distinctBy { it.name.substringBefore('/') } }
            // The first name needs no comment, each later one does.
            .flatMap { same -> same.drop(1).filterNot { it.hasReason } }
            .map { it.name }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun noNumberStandsInATextExceptInNames() {
        val names = Regex("""%\d\${'$'}s|24/7|\b[48]K\b""")
        val wrong = texts.filter { it.value.replace(names, "").any(Char::isDigit) }.map { it.name }
        assertEquals(emptyList<String>(), wrong)
    }
}
