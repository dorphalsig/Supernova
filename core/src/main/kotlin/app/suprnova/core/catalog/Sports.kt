package app.suprnova.core.catalog

import app.suprnova.core.common.Sport

interface SportRules {                                                      // null: not known, or a sport without a chip
    fun find(title: String, genres: List<String>, channel: String, country: String?, description: String): Sport?
}
