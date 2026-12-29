package app.suprnova.core.catalog

import java.text.Normalizer

/** The languages of movies. A language is a code such as "de", or one of the groups "nordic" and "exyu". */
interface MovieLanguages {
    /** The language of a movie by the mark of its name and the name of its category, or [NOT_STATED]. */
    fun of(mark: String?, category: String): String

    /** The codes that stand for the user's languages, best first: each language of the device, then the groups they are in. */
    fun own(deviceLanguages: List<String>): List<String>

    companion object {
        const val NOT_STATED = ""
    }
}

// movie-language-table.csv of the build spec: language, the codes of a mark, the words of a mark or a category.
private const val TABLE = """
en,EN ENG UK GB US USA CA AU NZ IE,english englisch anglais ingles inglese engels engelsk
de,DE GER DEU AT,german deutsch allemand aleman tedesco duits tysk
fr,FR FRA FRE QC,french francais franzosisch frances francese frans fransk vostfr vff vfq
es,ES ESP SPA LA LAT LATAM LATINO MX CO CL PE VE,spanish espanol castellano latino spanisch espagnol spagnolo spaans spansk
pt,PT POR BR BRA,portuguese portugues brasil brazil portugiesisch portugais
it,IT ITA,italian italiano italienisch italien
nl,NL NLD DUT,dutch nederlands nederland niederlandisch hollands
pl,PL POL,polish polski polskie polska polnisch
tr,TR TUR,turkish turkce turk turkisch
ar,AR ARA ARAB,arabic arab arabe arabisch عربي عربية العربية
fa,IR FA PER,persian farsi iran فارسی
el,GR EL GRE,greek ελληνικα ελληνικες griechisch
sq,AL SQ ALB,albanian shqip shqiptar albanisch
ro,RO ROM MD,romanian romana romanesc rumanisch
ru,RU RUS,russian русский русские russisch
uk,UA UKR,ukrainian українська українські
bg,BG BUL,bulgarian българия български
he,IL HE HEB,hebrew עברית israel
sv,SE SV SWE,swedish svensk svenska svenskt schwedisch
da,DK DA DAN,danish dansk danske danisch
no,NO NOR,norwegian norsk norske norge norwegisch
fi,FI FIN,finnish suomi suomen finnisch
is,IS ISL,icelandic islenska islands
nordic,SC SCAN NORDIC,nordic nordisk scandinavian scandinavia skandinavisk
exyu,EX EXYU YU,exyu ex-yu balkan
sr,RS SR SRB,serbian srpski
hr,HR CRO HRV,croatian hrvatski
bs,BA BIH,bosnian bosanski
sl,SI SLO,slovenian slovenski
mk,MK MKD,macedonian македонски
sk,SK SVK,slovak slovensky
cs,CZ CS CZE,czech cesky ceske
hu,HU HUN,hungarian magyar
lt,LT LTU,lithuanian lietuviu
lv,LV LVA,latvian latviesu
et,EE EST,estonian eesti
mt,MT MLT,maltese malti
ku,KU KUR KRD,kurdish kurdi sorani badini
az,AZ AZE,azerbaijani azerbaycan
hy,AM ARM,armenian
ka,GE GEO,georgian
hi,IN HI HIN,hindi bollywood
ta,TA TAM,tamil
te,TE TEL,telugu
ml,ML MAL,malayalam
kn,KN KAN,kannada
pa,PB PUN,punjabi
mr,MR MAR,marathi
gu,GU GUJ,gujarati
bn,BN BD BEN,bengali bangla
ur,PK UR URD,urdu pakistani pakistan
so,SO SOM,somali
fil,PH TL FIL,tagalog filipino pinoy philippines philippine
ja,JP JA JPN,japanese
ko,KR KO KOR,korean
zh,CN ZH CHN TW HK,chinese china mandarin cantonese
th,TH THA,thai
vi,VN VI VIE,vietnamese
id,ID IDN,indonesian indonesia
ms,MY MS MYS,malay malaysia
"""

// Android reads \w and \s differently from Java, so the classes are spelled out.
private val COMBINING = Regex("""\p{Mn}+""")
private val WORD = Regex("""[\p{L}\p{Nl}\p{No}]+""")
private val PARTS = Regex("[-/ ]")

// "EN - ACTION", "PL| KINO", "|DE| FILME", "[FR] DRAME", "PT/BR - TERROR", "DE"
private val CATEGORY_MARK = Regex("""[^\p{L}\p{N}_]*([A-Z0-9+]+(?:[-/ ][A-Z0-9+]+)*)[\s\p{Z}]*(?:[-–|:\])]|$)""")
private val INDIA = setOf("hi", "ta", "te", "ml", "kn", "pa", "mr", "gu", "bn", "ur")

/** Codes that devices report for a language which the table has under another code. */
private val DEVICE_CODES = mapOf("nb" to "no", "nn" to "no", "iw" to "he", "in" to "id", "tl" to "fil", "ckb" to "ku", "kmr" to "ku")
private val GROUPS = listOf("nordic" to setOf("sv", "da", "no", "fi", "is"), "exyu" to setOf("sr", "hr", "bs", "sl", "mk"))

/** The rules of `movie_languages.py` of the build spec. */
class RealMovieLanguages : MovieLanguages {
    private val codes = HashMap<String, String>()
    private val words = HashMap<String, String>()
    private val languages = HashSet<String>()

    init {
        for (row in TABLE.trim().lines()) {
            val (language, codeList, wordList) = row.split(',')
            languages += language
            codeList.split(' ').forEach { codes[it] = language }
            wordList.split(' ').forEach { words[wordsOf(it).joinToString("")] = language }
        }
    }

    override fun of(mark: String?, category: String): String {
        var found = fromMark(mark)
            ?: CATEGORY_MARK.matchAt(category, 0)?.let { fromMark(it.groupValues[1]) }
            ?: fromWords(category)
        // A mark for India names the country. The category says which of its languages.
        if (found == "hi") found = fromWords(category, INDIA) ?: found
        return found ?: MovieLanguages.NOT_STATED
    }

    override fun own(deviceLanguages: List<String>): List<String> {
        val single = deviceLanguages.map { DEVICE_CODES[it] ?: it }.filter { it in languages }.distinct()
        return single + GROUPS.filter { (_, members) -> single.any { it in members } }.map { it.first }
    }

    /** The first part of [mark] that is a code or a word: "AR-DE" gives ar, "AF-FR" gives fr, "NF" nothing. */
    private fun fromMark(mark: String?): String? =
        mark?.split(PARTS)?.firstNotNullOfOrNull { codes[it] ?: fromWords(it) }

    private fun fromWords(text: String, allowed: Set<String>? = null): String? =
        wordsOf(text).firstNotNullOfOrNull { word -> words[word]?.takeIf { allowed == null || it in allowed } }

    /** Lower case, without accents, cut at everything that is no letter. */
    private fun wordsOf(text: String): List<String> {
        val plain = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(COMBINING, "")
        return WORD.findAll(plain).map { it.value }.toList()
    }
}
