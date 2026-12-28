@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.suprnova.core.R

/**
 * Keeps the sound of a radio channel alive without the app on the screen, with a media notification. Media3 writes the
 * notification and moves the service into the foreground. [RealLeaving] starts and stops it.
 */
class RadioService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val radio = radio ?: return
        setListener(object : Listener {
            // Without the foreground Android would end the sound at any time, and the connection would stay open until then.
            override fun onForegroundServiceStartNotAllowedException() = radio.stop()
        })
        val stop = CommandButton.Builder(CommandButton.ICON_STOP).setPlayerCommand(Player.COMMAND_STOP)
            .setDisplayName(getString(R.string.player_stop)).build()
        val session = MediaSession.Builder(this, radio).setMediaButtonPreferences(listOf(stop))
            .apply { openApp()?.let(::setSessionActivity) }.build()
        this.session = session
        addSession(session)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // The radio ended before the service was there.
        if (session == null) stopSelf()
        // In a new process nothing plays, so Android must not start the service again.
        return START_NOT_STICKY
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }

    /** A tap on the notification brings the app back as its icon does, so that no second activity opens. */
    private fun openApp(): PendingIntent? {
        val open = if (packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
            packageManager.getLeanbackLaunchIntentForPackage(packageName)
        } else {
            packageManager.getLaunchIntentForPackage(packageName)
        }
        return open?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
    }

    internal companion object {
        /** What the service shows. Android creates the service itself, so it cannot be handed over. Only on main. */
        var radio: RadioPlayer? = null
    }
}
