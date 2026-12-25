package app.suprnova.core.screens

import app.suprnova.core.common.TitleId
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.GridProgram
import app.suprnova.core.storage.OpenList
import java.time.LocalDate
import kotlinx.coroutines.flow.StateFlow

interface ScheduleViewModel {
    val state: StateFlow<ScheduleState?>                                      // null: still loading
    fun open(title: TitleId, list: OpenList)                                  // called once by the frame, with the list it came from
    fun chooseDay(day: LocalDate)
    fun watch()
}

data class ScheduleState(val channel: ChannelCard, val days: List<LocalDate>, val day: LocalDate, val programs: List<GridProgram>, val timesChecked: Boolean)
