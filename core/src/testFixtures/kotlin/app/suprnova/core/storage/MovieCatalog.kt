package app.suprnova.core.storage

/**
 * Invented movies as SQL for an empty database, for the tests of the movie wall on the computer and on a device. All are of
 * account 1. Many have the same time and many have none, and every [ADULT_EVERY]th one is in an adult category.
 */
object MovieCatalog {
    const val MOVIES = 190_000
    const val ADULT_EVERY = 50

    /** The account, the owner's profile and [count] movies. The IDs of the movies are 1 to [count]. */
    fun statements(count: Int = MOVIES): List<String> {
        val numbers = "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $count)"
        return listOf(
            "INSERT INTO account (id, name, created_at) VALUES (1, 'a', 0)",
            "INSERT INTO profile (id, type, name, avatar_seed) VALUES (1, 0, '', 0)",
            "INSERT INTO category (id, account_id, type, provider_id, name, position, adult) VALUES (1, 1, 1, '1', 'Films', 0, 0)",
            "INSERT INTO category (id, account_id, type, provider_id, name, position, adult) VALUES (2, 1, 1, '2', 'XXX', 1, 1)",
            // 7 movies share each time, and every 10th has none, stored as 0.
            """$numbers INSERT INTO listing (id, account_id, type, provider_id, fingerprint, raw_name, name, sort_key, added)
               SELECT i, 1, 1, i, 0, 'EN - Movie ' || i || ' (2015)', 'm', 'm', CASE i % 10 WHEN 0 THEN 0 ELSE 1000 + i / 7 END FROM n""",
            "$numbers INSERT INTO listing_category (listing_id, category_id) SELECT i, CASE i % $ADULT_EVERY WHEN 0 THEN 2 ELSE 1 END FROM n",
        )
    }

    /** The `added` of the movie with the ID [id]. */
    fun addedOf(id: Long): Long = if (id % 10 == 0L) 0 else 1000 + id / 7
}
