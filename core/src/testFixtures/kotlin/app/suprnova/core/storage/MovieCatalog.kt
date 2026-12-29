package app.suprnova.core.storage

/**
 * Invented movies as SQL for an empty database, for the tests of the movie wall on the computer and on a device. All are of
 * account 1. Many have the same time and many have none, and every [ADULT_EVERY]th one is in an adult category.
 */
object MovieCatalog {
    const val MOVIES = 190_000
    const val ADULT_EVERY = 50

    /** The account, the owner's profile and [count] movies. The IDs of the movies are 1 to [count]. */
    fun statements(count: Int = MOVIES): List<String> = listOf(
        "INSERT INTO account (id, name, created_at) VALUES (1, 'a', 0)",
        "INSERT INTO profile (id, type, name, avatar_seed) VALUES (1, 0, '', 0)",
    ) + movies(count, category = 1, first = 0, newer = 0)

    /**
     * [count] movies for account 1 of an app that is set up, for a device test. Their IDs, those of their categories and their
     * times lie above what the fake provider brings, so they are the newest.
     */
    fun additions(count: Int = MOVIES): List<String> =
        movies(count, category = 1001, first = 1_000_000, newer = 1_800_000_000) +
            // In the language of an English device, so that they show without a choice there.
            "UPDATE listing SET language = 'en' WHERE id > 1000000"

    private fun movies(count: Int, category: Int, first: Int, newer: Long): List<String> {
        val numbers = "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $count)"
        val adult = category + 1
        return listOf(
            "INSERT INTO category (id, account_id, type, provider_id, name, position, adult) VALUES ($category, 1, 1, 'c$category', 'Films', 0, 0)",
            "INSERT INTO category (id, account_id, type, provider_id, name, position, adult) VALUES ($adult, 1, 1, 'c$adult', 'XXX', 1, 1)",
            // 7 movies share each time, and every 10th has none, stored as 0.
            """$numbers INSERT INTO listing (id, account_id, type, provider_id, fingerprint, raw_name, name, sort_key, added)
               SELECT $first + i, 1, 1, $first + i, 0, 'EN - Movie ' || i || ' (2015)', 'm', 'm',
                   CASE i % 10 WHEN 0 THEN 0 ELSE $newer + 1000 + i / 7 END FROM n""",
            "$numbers INSERT INTO listing_category (listing_id, category_id) " +
                "SELECT $first + i, CASE i % $ADULT_EVERY WHEN 0 THEN $adult ELSE $category END FROM n",
        )
    }

    /** The `added` of the movie with the ID [id]. */
    fun addedOf(id: Long): Long = if (id % 10 == 0L) 0 else 1000 + id / 7
}
