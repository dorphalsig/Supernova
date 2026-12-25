package app.suprnova.core.storage

/**
 * The largest catalog that Live TV has to stay fast with: 57,500 invented channels and 1 million programs, as SQL for an empty
 * database. Every channel is in Everything and in one of two countries. A tenth of them are Sports channels.
 */
object LargeCatalog {
    const val CHANNELS = 57_500
    const val PROGRAMS = 1_000_000
    const val GUIDE_CHANNELS = 10_000
    const val NOW = 1_800_000_000L

    private fun numbers(count: Int) = "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $count)"

    private const val PER_GUIDE_CHANNEL = PROGRAMS / GUIDE_CHANNELS
    private const val FIRST_START = NOW - 12 * 3600

    val statements: List<String> = listOf(
        "INSERT INTO account (id, name, created_at) VALUES (1, 'a', 0)",
        "INSERT INTO profile (id, type, name, avatar_seed) VALUES (1, 0, '', 0)",
        "${numbers(200)} INSERT INTO category (id, account_id, type, provider_id, name, position) SELECT i, 1, 0, i, 'Category ' || i, i FROM n",
        """${numbers(CHANNELS)} INSERT INTO title (id, account_id, type, name, sort_key, country, number, topic, qualities)
           SELECT i, 1, 0, 'Channel ' || i, 'channel ' || i, CASE i % 2 WHEN 0 THEN 'DE' ELSE 'GB' END, i, i % 14 + 1, 4 FROM n""",
        """${numbers(CHANNELS)} INSERT INTO listing (id, account_id, type, provider_id, fingerprint, title_id, raw_name, name, sort_key, number)
           SELECT i, 1, 0, i, 0, i, 'raw ' || i, 'Channel ' || i, 'channel ' || i, i FROM n""",
        "${numbers(CHANNELS)} INSERT INTO listing_category (listing_id, category_id) SELECT i, i % 200 + 1 FROM n",
        "INSERT INTO guide_file (id, key) VALUES (1, 'file')",
        "${numbers(GUIDE_CHANNELS)} INSERT INTO guide_channel (id, guide_file_id, xmltv_id, names, last_refresh) SELECT i, 1, i, 'g', 1 FROM n",
        "${numbers(1000)} INSERT INTO program_title (id, name) SELECT i, 'Program ' || i FROM n",
        """${numbers(PROGRAMS)} INSERT INTO program (guide_channel_id, start, stop, title_id, refresh)
           SELECT (i - 1) / $PER_GUIDE_CHANNEL + 1, $FIRST_START + ((i - 1) % $PER_GUIDE_CHANNEL) * 3600,
             $FIRST_START + ((i - 1) % $PER_GUIDE_CHANNEL) * 3600 + 3600, (i - 1) % 1000 + 1, 1 FROM n""",
        """INSERT INTO sport_program (program_id, guide_channel_id, start, stop, sport, is_match)
           SELECT id, guide_channel_id, start, stop, id % 22 + 1, 1 FROM program WHERE id % 10 = 0""",
        """INSERT INTO live (account_id, title_id, scope, topic, place, is_main, adult, chip, guide_channel_id, guide_until)
           SELECT 1, t.id, s.scope, t.topic, t.number, 1, 0, '', (t.id - 1) % $GUIDE_CHANNELS + 1,
             $FIRST_START + $PER_GUIDE_CHANNEL * 3600
           FROM title t CROSS JOIN (SELECT '*' AS scope UNION ALL SELECT 'c') s""",
        "UPDATE live SET scope = 'c:' || (SELECT country FROM title WHERE title.id = live.title_id) WHERE scope = 'c'",
        "${numbers(100)} INSERT INTO saved_entry (id, account_id, type, provider_id, raw_name, name, title_id) SELECT i, 1, 0, i, 'r', 'n', i FROM n",
        "${numbers(100)} INSERT INTO favorite (profile_id, saved_entry_id, position) SELECT 1, i, i FROM n",
    )
}
