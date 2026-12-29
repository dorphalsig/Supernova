package app.suprnova.core.parts

import app.suprnova.core.catalog.MovieName
import app.suprnova.core.catalog.MovieTitles
import app.suprnova.core.catalog.MovieLanguages
import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.catalog.ChannelRules
import app.suprnova.core.catalog.ChannelRulesMaker
import app.suprnova.core.catalog.ChannelTitle
import app.suprnova.core.catalog.CleanChannel
import app.suprnova.core.catalog.IndexMatch
import app.suprnova.core.catalog.NameIndex
import app.suprnova.core.catalog.NameIndexMaker
import app.suprnova.core.catalog.OrgChannel
import app.suprnova.core.catalog.ParsedName
import app.suprnova.core.catalog.RawChannel
import app.suprnova.core.catalog.ReferenceReader
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.catalog.SportRules
import app.suprnova.core.common.SeriesTitle
import app.suprnova.core.common.Sport
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

class FakeChannelRules(val calls: Calls = Calls()) : ChannelRules {
    override fun clean(raw: List<RawChannel>, today: LocalDate, zone: ZoneId): List<CleanChannel> = calls.answer("clean", raw, today, zone)
    override fun sort(channels: List<CleanChannel>, seriesTitles: List<SeriesTitle>): List<SortedChannel> = calls.answer("sort", channels, seriesTitles)
    override fun titles(channels: List<SortedChannel>): List<ChannelTitle> = calls.answer("titles", channels)
}

class FakeChannelRulesMaker(val calls: Calls = Calls()) : ChannelRulesMaker {
    override fun make(reference: ChannelReference): ChannelRules = calls.answer("make", reference)
}

class FakeReferenceReader(val calls: Calls = Calls()) : ReferenceReader {
    override fun read(folder: File, version: Long): ChannelReference? = calls.answer("read", folder, version)
}

class FakeNameIndex(val calls: Calls = Calls()) : NameIndex {
    override fun find(name: ParsedName, area: Set<String>): IndexMatch = calls.answer("find", name, area)
    override fun match(name: ParsedName): IndexMatch = calls.answer("match", name)
    override fun seenIn(channel: String, country: String): Boolean = calls.answer("seenIn", channel, country)
    override fun sameName(name: ParsedName): Set<String> = calls.answer("sameName", name)
    override fun sharedTypes(name: ParsedName, groups: Map<String, String>): Set<String> = calls.answer("sharedTypes", name, groups)
    override fun familyTypes(base: String, country: String, groups: Map<String, String>): Set<String> = calls.answer("familyTypes", base, country, groups)
    override fun stations(callSign: String): Set<String> = calls.answer("stations", callSign)
    override fun channel(id: String): OrgChannel? = calls.answer("channel", id)
    override fun isActive(id: String): Boolean = calls.answer("isActive", id)
}

class FakeNameIndexMaker(val calls: Calls = Calls()) : NameIndexMaker {
    override fun make(reference: ChannelReference): NameIndex = calls.answer("make", reference)
}

class FakeSportRules(val calls: Calls = Calls()) : SportRules {
    override fun find(title: String, genres: List<String>, channel: String, country: String?, description: String): Sport? =
        calls.answer("find", title, genres, channel, country, description)
}

class FakeMovieLanguages(val calls: Calls = Calls()) : MovieLanguages {
    override fun of(mark: String?, category: String): String = calls.answer("of", mark, category)
    override fun own(deviceLanguages: List<String>): List<String> = calls.answer("own", deviceLanguages)
}

class FakeMovieTitles(val calls: Calls = Calls()) : MovieTitles {
    override fun cut(rawName: String): MovieName = calls.answer("cut", rawName)
    override fun isAdultCategory(name: String): Boolean = calls.answer("isAdultCategory", name)
}
