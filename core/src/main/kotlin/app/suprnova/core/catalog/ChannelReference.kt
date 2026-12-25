package app.suprnova.core.catalog

import java.io.File
import java.io.InputStream

class ChannelReference(val version: Long,                                   // UTC seconds of the download. 0 for EMPTY
                       val channels: List<OrgChannel>, val feeds: List<OrgFeed>, val logos: List<OrgLogo>,
                       val regions: Map<String, Set<String>>, val countries: List<OrgCountry>,
                       val cities: List<OrgCity>, val states: List<OrgState>) {
    companion object { val EMPTY = ChannelReference(0, emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList(), emptyList()) }
}

data class OrgChannel(val id: String, val name: String, val altNames: List<String>, val country: String, val categories: List<String>,
                      val isNsfw: Boolean, val isClosed: Boolean, val replacedBy: String?)

data class OrgFeed(val channel: String, val id: String, val name: String, val altNames: List<String>, val isMain: Boolean, val broadcastArea: List<String>)

data class OrgLogo(val channel: String, val feed: String?, val inUse: Boolean, val format: String, val url: String)

data class OrgCountry(val code: String, val name: String)

data class OrgCity(val country: String, val state: String?, val code: String, val name: String)

data class OrgState(val country: String, val code: String, val name: String, val parent: String?)

interface ReferenceReader { fun read(folder: File, version: Long): ChannelReference? }              // null: missing, or a column is missing

class RuleTables(private val open: (String) -> InputStream) {               // the shipped CSV files in core/src/main/assets/rules/
    fun rows(file: String): List<Map<String, String>> = TODO("written by the task of ReferenceReader")
}

interface NameIndex {                                                       // rules.Reference. One is made for each sorting and each guide round
    fun find(name: ParsedName, area: Set<String> = emptySet()): IndexMatch
    fun match(name: ParsedName): IndexMatch
    fun seenIn(channel: String, country: String): Boolean
    fun sameName(name: ParsedName): Set<String>
    fun sharedTypes(name: ParsedName, groups: Map<String, String>): Set<String>
    fun familyTypes(base: String, country: String, groups: Map<String, String>): Set<String>
    fun stations(callSign: String): Set<String>
    fun channel(id: String): OrgChannel?
    fun isActive(id: String): Boolean
}

data class IndexMatch(val channel: String?, val rule: String)               // rule: the reason if channel is null

interface NameIndexMaker { fun make(reference: ChannelReference): NameIndex }

object Areas { val countries: Map<String, Set<String>> = TODO("live_groups.AREA_COUNTRIES") }        // "Arabic" to its country codes
