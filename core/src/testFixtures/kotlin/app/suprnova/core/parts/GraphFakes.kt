package app.suprnova.core.parts

import app.suprnova.core.graph.AppParts
import app.suprnova.core.images.Backdrop
import app.suprnova.core.images.ChannelLogo
import app.suprnova.core.images.Poster
import app.suprnova.core.playback.Leaving
import app.suprnova.core.playback.VideoArea
import app.suprnova.core.screens.ViewModels
import app.suprnova.core.sync.DailyWork

class FakeAppParts(val calls: Calls = Calls()) : AppParts {
    override val viewModels: ViewModels get() = calls.answer("viewModels")
    override val leaving: Leaving get() = calls.answer("leaving")
    override val dailyWork: DailyWork get() = calls.answer("dailyWork")
    override val videoArea: VideoArea get() = calls.answer("videoArea")
    override val channelLogo: ChannelLogo get() = calls.answer("channelLogo")
    override val poster: Poster get() = calls.answer("poster")
    override val backdrop: Backdrop get() = calls.answer("backdrop")
}
