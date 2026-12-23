package probe

import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File

/** All steps against a large provider, in the heap of the TV. Runs only with -Pprovider=<server address>. */
class ScaleTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun largeProvider() {
        val server = System.getProperty("provider")
        assumeTrue(server != null)
        val account = Account(server!!, "testuser", "testpass")
        val report = Report().also { account.hideIn(it) }
        val dir = folder.newFolder()
        val http = httpClient()
        CatalogDb(File(dir, "c.db").path).use { db ->
            CatalogTest(Xc(account, http, dir), db, report, dir, {}).run()
            CatalogTest(Xc(account, http, dir), db, report, dir, {}).run()
            SearchTest(db, report) {}.run()
            GuideTest(account, http, db, report, dir, {}, publicFiles = emptyList()).run()
        }
        File("build/scale-report.txt").writeText(report.render())
    }
}
