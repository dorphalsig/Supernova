package app.suprnova.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

/** Does each stored number keep the meaning that database.md gives it? A stored database depends on it. */
class FixedNumbersTest {
    private fun check(table: String, numbers: Map<String, Int>) =
        assertEquals(table.trim().split(Regex("\\s*,\\s*")).associate { it.substringAfter(' ') to it.substringBefore(' ').toInt() }, numbers)

    @Test fun listType() = check(
        """0 LIVE, 1 MOVIE, 2 SERIES""",
        ListType.entries.associate { it.name to it.number },
    )

    @Test fun accountStatus() = check(
        """0 ACTIVE, 1 EXPIRED, 2 LOGIN_REFUSED""",
        AccountStatus.entries.associate { it.name to it.number },
    )

    @Test fun profileType() = check(
        """0 OWNER, 1 STANDARD, 2 KIDS, 3 ADULT""",
        ProfileType.entries.associate { it.name to it.number },
    )

    @Test fun quality() = check(
        """0 NONE, 1 SD, 2 HD, 3 FHD, 4 UHD_4K, 5 UHD_8K""",
        Quality.entries.associate { it.name to it.number },
    )

    @Test fun slot() = check(
        """0 NONE, 1 EVENT, 2 UNNAMED, 3 EMPTY, 4 OVER""",
        Slot.entries.associate { it.name to it.number },
    )

    @Test fun programType() = check(
        """0 UNKNOWN, 1 MOVIE, 2 EPISODE, 3 SPORT, 4 NEWS, 5 OTHER""",
        ProgramType.entries.associate { it.name to it.number },
    )

    @Test fun hostPurpose() = check(
        """0 PICTURE, 1 PROVIDER, 2 STREAM, 3 PUBLIC_FILE""",
        HostPurpose.entries.associate { it.name to it.number },
    )

    @Test fun sport() = check(
        """1 FOOTBALL, 2 AMERICAN_FOOTBALL, 3 BASKETBALL, 4 HANDBALL, 5 VOLLEYBALL, 6 ICE_HOCKEY, 7 TENNIS, 
            8 PADEL, 9 GOLF, 10 MOTORSPORT, 11 CYCLING, 12 CRICKET, 13 RUGBY, 14 BASEBALL, 15 BOXING, 
            16 WRESTLING, 17 DARTS, 18 SNOOKER, 19 ATHLETICS, 20 SWIMMING, 21 HORSES, 22 WINTER_SPORTS""",
        Sport.entries.associate { it.name to it.number },
    )

    @Test fun topic() = check(
        """1 ENTERTAINMENT, 2 MOVIES, 3 SPORTS, 4 NEWS, 5 KIDS, 6 DOCUMENTARY, 7 LIFESTYLE, 8 MUSIC, 9 RELIGION, 
            10 SHOPPING, 11 LOCAL, 12 ALWAYS_ON, 13 RADIO, 14 OTHER, 15 EVENT_SLOT, 16 UNNAMED_SLOT""",
        Topic.entries.associate { it.name to it.number },
    )

    @Test fun syncStep() = check(
        """0 LOGIN_CHECK, 1 CONFIG_FILE, 2 LIVE_CATEGORIES, 3 MOVIE_CATEGORIES, 4 SERIES_CATEGORIES, 5 CHANNELS, 
            6 CHANNEL_REFERENCE, 7 SORT_CHANNELS, 8 MOVIES, 9 SERIES, 10 PROVIDER_GUIDE, 11 PUBLIC_GUIDE, 
            12 CLEANUP""",
        SyncStep.entries.associate { it.name to it.number },
    )

    @Test fun settingNames() = assertEquals(
        "setup_finished privacy_notice_seen low_memory_notice_seen account_in_use profile_in_use public_guides channel_reference provider_pictures picture_notice_seen only_with_guide debug_log pin_failures pin_wait_started pin_wait_boot".split(" "),
        SettingName.entries.map { it.name.lowercase() },
    )
}
