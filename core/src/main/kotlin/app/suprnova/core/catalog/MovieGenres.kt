package app.suprnova.core.catalog

/** The genres of movies. The database stores [number], so it never changes. */
enum class Genre(val number: Int) {
    ACTION(1), COMEDY(2), DRAMA(3), THRILLER(4), CRIME(5), HORROR(6), SCIFI(7), ROMANCE(8), FAMILY(9),
    ANIMATION(10), ANIME(11), DOCUMENTARY(12), WAR_HISTORY(13), MUSIC(14), WESTERN(15), REALITY(16), SOAP(17), SPORTS(18),
}

/** The genres of movies, which only the name of a category says. */
interface MovieGenres {
    /** The genres that the name of a category gives, in the order of their numbers. Empty if it names none. */
    fun of(category: String): Set<Genre>
}

// movie-genre-table.csv of the build spec: genre, the words of a category. With "=" a word must be the whole word.
private const val TABLE = """
ACTION,action aktion akcja akcia aksiyon azione accion acao actiune avontuur adventur aventur avventur abenteuer aventyr eventyr macera przygod toiminta seikkailu боевик екшън приключени δραση περιπετεια حركة اكشن اکشن אקשן =combat martiaux
COMEDY,comed comic commedia comedie komod komed komoed vigjatek stand-up standup humor κωμωδι комеди комедия كوميد کمدی کوميدي طنز קומדי
DRAMA,=dram drama drame dramat dramma draama δραμα драма دراما درام דרמה
THRILLER,thriller mystery myster mistero misteri mister misterio mystik tajemnic gizem rejtely suspense suspans μυστηρι мистери غموض معمایی מסתורין מתח
CRIME,crim krim krymina misdaad suc rikos bunugyi investigation αστυνομικ εγκλημα криминал детектив جريمة جنایی פשע
HORROR,horror horreur terror skrack korku رعب ترسناک
SCIFI,sci-fi science-fiction =science scifi fantas fantaz fantastiqu fantascienza bilim =nf =sf φαντασ фэнтези фантастика фентъзи خيال فانتزی מדע
ROMANCE,roman romanc romantic romantik romantiek liebesfilm ρομαντικ عاشقان
FAMILY,famil famiglia familj aile kid kids kinder kinderen kind enfant infantil bambin barn børn born cocuk dzieci femij krakkar lapset ninas детск деца дети семейн παιδικ οικογενειακ اطفال عائلي خانوادگی کودک ילדים משפחה nickelodeon
ANIMATION,animat animac animaz anime-film animasyon animert animerat animowan cartoon мультфильм анимац κινουμενα رسوم كرتون کارتون אנימציה =dreamworks
ANIME,=anime =animes =animi manga animee crunchyroll ghibli انمي انیمه انمی
DOCUMENTARY,docu doku ντοκ документал belgesel وثائقي مستند דוקו תעודה דוקומנטרי =wissen
WAR_HISTORY,=war =krig guerre kriegs savas razboi histor =history =historie historiqu biograf biograph biopic πολεμικ ιστορικ война военн حرب تاریخی מלחמה היסטוריה politic
MUSIC,musi musiqu music muzik muziek concert karaoke καραοκε اغاني naat nasheed
WESTERN,western vastern faroeste =vahsi γουεστερν вестерн غربي
REALITY,reality realit talk talkshow podcast wrklichkeit virkelighed gerceklik ριαλιτι واقع بودكاست حوار ריאליטי דיבורים =news tosi-tv reailty تاک رئالیتی مسابقه مشاهير
SOAP,=soap telenovel novela pembe σαπουνοπερα צסבון סבון صابونية
SPORTS,sport soccer football fussball futbol baseball basketball hockey rugby =ufc =wwe =f1 formula boxing wrestling =golf =moto cyclisme handball =afl =wrc رياض مصارع المباريات fifa ورزشی workout
"""

// Android reads \w and \s differently from Java, so the classes are spelled out.
private const val WORD = """[\p{L}\p{N}_]"""
private val ADULT_SWIM = Regex("""adult[\s\p{Z}-]swim""")
private val ANIME = Regex("""(?<!$WORD)animee?(?!$WORD)|انمي|انیمه""")

/** The rules of `movie_genres.py` of the build spec. */
class RealMovieGenres : MovieGenres {
    private val rules: Map<Genre, Regex> = TABLE.trim().lines().associate { row ->
        val (genre, words) = row.split(',')
        Genre.valueOf(genre) to Regex(
            words.split(' ').joinToString("|") { word ->
                val whole = word.startsWith('=')
                val start = """(?<!$WORD)""" + Regex.escape(NameRules.fold(word.removePrefix("=")))
                if (whole) "$start(?!$WORD)" else start
            },
        )
    }

    override fun of(category: String): Set<Genre> {
        // "Adult Swim" is a channel for cartoons.
        val name = ADULT_SWIM.replace(NameRules.fold(category), " animation ")
        val found = Genre.entries.filterTo(LinkedHashSet()) { rules.getValue(it).containsMatchIn(name) }
        // A name that says anime does not count as animation too.
        if (ANIME.containsMatchIn(name)) found -= Genre.ANIMATION
        return found
    }
}
