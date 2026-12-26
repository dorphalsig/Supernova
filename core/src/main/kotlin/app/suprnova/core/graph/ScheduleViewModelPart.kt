package app.suprnova.core.graph

import androidx.lifecycle.ViewModel
import app.suprnova.core.storage.OpenList
import app.suprnova.core.common.TitleId
import app.suprnova.core.screens.ScheduleState
import app.suprnova.core.screens.ScheduleViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/** Has no schedule until the task of the logic writes it. Its state has no room for a text, so it stays at "loading". */
internal fun scheduleViewModelPart(graph: CoreGraph): ScheduleViewModel = NoScheduleViewModel()

private class NoScheduleViewModel : ViewModel(), ScheduleViewModel {
    override val state = MutableStateFlow<ScheduleState?>(null).asStateFlow()
    override fun open(title: TitleId, list: OpenList) = Unit
    override fun chooseDay(day: LocalDate) = Unit
    override fun watch() = Unit
}
