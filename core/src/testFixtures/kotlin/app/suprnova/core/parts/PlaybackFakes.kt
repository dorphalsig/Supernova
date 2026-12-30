package app.suprnova.core.parts

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.TitleId
import app.suprnova.core.images.ChannelLogo
import app.suprnova.core.playback.LeaveAction
import app.suprnova.core.playback.Leaving
import app.suprnova.core.playback.MovieTracks
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.Progress
import app.suprnova.core.playback.StreamFacts
import app.suprnova.core.playback.TitlePlayer
import app.suprnova.core.playback.TitleState
import app.suprnova.core.playback.Tuner
import app.suprnova.core.playback.VideoArea
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.OpenList
import kotlinx.coroutines.flow.StateFlow

class FakeTuner(val calls: Calls = Calls()) : Tuner {
    override fun tune(filter: Filter, title: TitleId, list: OpenList, listing: ListingId?) = calls.done("tune", filter, title, list, listing)
    override fun step(up: Boolean) = calls.done("step", up)
    override fun useList(list: OpenList) = calls.done("useList", list)
    override fun retry() = calls.done("retry")
    override fun stopTrying() = calls.done("stopTrying")
    override fun stop() = calls.done("stop")
    override fun selectAudio(id: String) = calls.done("selectAudio", id)
    override fun selectSubtitles(id: String?) = calls.done("selectSubtitles", id)
    override val state: StateFlow<PlayerState> get() = calls.answer("state")
    override val list: StateFlow<OpenList?> get() = calls.answer("list")
    override val stream: StateFlow<StreamFacts?> get() = calls.answer("stream")
}

class FakeTitlePlayer(val calls: Calls = Calls()) : TitlePlayer {
    override fun play(filter: Filter, movie: MovieId, fromMs: Long) = calls.done("play", filter, movie, fromMs)
    override fun pause() = calls.done("pause")
    override fun goOn() = calls.done("goOn")
    override fun seekTo(positionMs: Long) = calls.done("seekTo", positionMs)
    override fun retry() = calls.done("retry")
    override fun stopTrying() = calls.done("stopTrying")
    override fun stop() = calls.done("stop")
    override fun selectAudio(id: String) = calls.done("selectAudio", id)
    override fun selectSubtitles(id: String?) = calls.done("selectSubtitles", id)
    override val state: StateFlow<TitleState> get() = calls.answer("state")
    override val progress: StateFlow<Progress> get() = calls.answer("progress")
    override val tracks: StateFlow<MovieTracks> get() = calls.answer("tracks")
}

class FakeLeaving(val calls: Calls = Calls()) : Leaving {
    override fun leave(pipAllowed: Boolean): LeaveAction = calls.answer("leave", pipAllowed)
    override fun hidden() = calls.done("hidden")
    override fun windowClosed() = calls.done("windowClosed")
}

class FakeVideoArea(val calls: Calls = Calls()) : VideoArea {
    @Composable
    override fun Show(modifier: Modifier) = calls.done("Show", modifier)
}

class FakeChannelLogo(val calls: Calls = Calls()) : ChannelLogo {
    @Composable
    override fun Show(source: LogoSource, modifier: Modifier) = calls.done("Show", source, modifier)
}
