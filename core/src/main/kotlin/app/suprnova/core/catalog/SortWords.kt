package app.suprnova.core.catalog

// The word lists of live_groups.py and vod_groups.py, copied from the scripts. Do not edit single words here without them.

/** Words in a channel or category name and their group, checked in this order. A star allows any ending or beginning. */
internal val GROUP_WORDS: List<Pair<String, String>> = listOf(
    "Adult" to (
        "xxx adult porn* erotic* erotik* playboy hustler brazzers dorcel 18+"),
    "Kids" to (
        "kids junior jr baby babytv toddler* cartoon* toon* nick nickelodeon nicktoons disney boomerang kika enfants jeunesse " +
        "infantil ninos bambini kinder children* dzieci cocuk* detsky deti gulli cartoonito pogo kidz crianca* kinderen barn " +
        "femije lapset παιδια παιδικα اطفال"),
    "Sports" to (
        "sport* *sport *sports espn* football futbol* fussball soccer golf tennis cricket rugby nba wnba nfl nhl mlb ufc wwe " +
        "desporto* spor* αθλητικα رياضه racing motorsport* f1 deportes* esporte* calcio eurosport boxing fight* hockey basketball " +
        "league liga bundesliga laliga ligue spor arena* olympic*"),
    "News" to (
        "news* *news noticias noticia nachrichten info* haber* cnn cnbc bloomberg business weather meteo parliament* parlament* " +
        "senate senado noticiero notizie nieuws wiadomosci actualites cspan samachar khabar vesti akhbar headline* lajme " +
        "informacyjne الاخبار government gov council"),
    "Religion" to (
        "god jesus church gospel faith bible islam* quran koran catholic* christian* cristo dios ewtn bhakti temple hope fetare " +
        "quran القران مسيحيه اسلاميه مسلم iglesia evangel* prayer sharia makkah madinah sunnah gurbani divya aastha sanskar " +
        "trinity"),
    "Shopping" to (
        "shop* *shop qvc hsn teleshopping shopping juwelo jewel* gems* compras vente teleachat"),
    "Music" to (
        "music* musik* musique* musica* mtv vh1 radio hits vevo jazz rock pop hiphop dance karaoke concert* melody stingray trace " +
        "mezzo dj fm sangeet muzik* muzyk* muzyczne muziek musicas μουσικη موسيقي اغاني"),
    "Movies" to (
        "movie* cinema* cine* film* *film kino* hbo* showtime starz cinemax hollywood bollywood talkies sinema* peliculas telecine " +
        "blockbuster thriller westerns fimler σινεμα"),
    "Sports" to (
        "dazn"),
    "Documentary" to (
        "documentary documentaries docu* doku* discovery history historia histoire geo geographic natgeo science nature animal* " +
        "planet wild earth education* edu university learning knowledge arte culture kultur* cultura* museum viasat explore* " +
        "wissen belgesel documenter ντοκιμαντερ وثائقي وثائقيه"),
    "Lifestyle" to (
        "food cooking cuisine kitchen gourmet cocina travel voyage* style lifestyle fashion home garden hgtv health wellness " +
        "living hunting fishing outdoor* auto cars motor* moto relax women woman tlc"),
    "Entertainment" to (
        "family familie comedy drama* series serie serien entertainment classic* retro reality general entertain* soap novela* " +
        "telenovela* sitcom variety dizi* humor"),
)

/** Groups of a series and the beginnings of their words. "=" in front means the whole word. The order counts for a theme. */
internal val GENRE_STEMS: List<Pair<String, String>> = listOf(
    "Action & adventure" to (
        "action aktion akcja akcia aksiyon azione accion acao actiune avontuur adventur aventur avventur abenteuer aventyr eventyr " +
        "macera przygod toiminta seikkailu боевик екшън приключени δραση περιπετεια حركة اكشن اکشن אקשן =combat martiaux"),
    "Comedy" to (
        "comed comic commedia comedie komod komed komoed vigjatek stand-up standup humor κωμωδι комеди комедия كوميد کمدی کوميدي " +
        "طنز קומדי"),
    "Drama" to (
        "=dram drama drame dramat dramma draama δραμα драма دراما درام דרמה"),
    "Thriller & mystery" to (
        "thriller mystery myster mistero misteri mister misterio mystik tajemnic gizem rejtely suspense suspans μυστηρι мистери " +
        "غموض معمایی מסתורין מתח"),
    "Crime" to (
        "crim krim krymina misdaad suc rikos bunugyi investigation αστυνομικ εγκλημα криминал детектив جريمة جنایی פשע"),
    "Horror" to (
        "horror horreur terror skrack korku رعب ترسناک"),
    "Sci-fi & fantasy" to (
        "sci-fi science-fiction =science scifi fantas fantaz fantastiqu fantascienza bilim =nf =sf φαντασ фэнтези фантастика " +
        "фентъзи خيال فانتزی מדע"),
    "Romance" to (
        "roman romanc romantic romantik romantiek liebesfilm ρομαντικ عاشقان"),
    "Family & kids" to (
        "famil famiglia familj aile kid kids kinder kinderen kind enfant infantil bambin barn børn born cocuk dzieci femij krakkar " +
        "lapset ninas детск деца дети семейн παιδικ οικογενειακ اطفال عائلي خانوادگی کودک ילדים משפחה nickelodeon"),
    "Animation" to (
        "animat animac animaz anime-film animasyon animert animerat animowan cartoon мультфильм анимац κινουμενα رسوم كرتون کارتون " +
        "אנימציה =dreamworks"),
    "Anime" to (
        "=anime =animes =animi manga animee crunchyroll ghibli انمي انیمه انمی"),
    "Documentary" to (
        "docu doku ντοκ документал belgesel وثائقي مستند דוקו תעודה דוקומנטרי =wissen"),
    "War & history" to (
        "=war =krig guerre kriegs savas razboi histor =history =historie historiqu biograf biograph biopic πολεμικ ιστορικ война " +
        "военн حرب تاریخی מלחמה היסטוריה politic"),
    "Music" to (
        "musi musiqu music muzik muziek concert karaoke καραοκε اغاني naat nasheed"),
    "Western" to (
        "western vastern faroeste =vahsi γουεστερν вестерн غربي"),
    "Reality & talk" to (
        "reality realit talk talkshow podcast wrklichkeit virkelighed gerceklik ριαλιτι واقع بودكاست حوار ריאליטי דיבורים =news " +
        "tosi-tv reailty تاک رئالیتی مسابقه مشاهير"),
    "Soap" to (
        "=soap telenovel novela pembe σαπουνοπερα צסבון סבון صابونية"),
    "Sports" to (
        "sport soccer football fussball futbol baseball basketball hockey rugby =ufc =wwe =f1 formula boxing wrestling =golf =moto " +
        "cyclisme handball =afl =wrc رياض مصارع المباريات fifa ورزشی workout"),
)
