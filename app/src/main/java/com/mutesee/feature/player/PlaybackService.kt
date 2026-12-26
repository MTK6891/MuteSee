package com.mutesee.feature.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.mutesee.MainActivity
import com.mutesee.R
import com.mutesee.ZeroApp

/**
 * Hosts the MediaSession for the app's single ExoPlayer so Android can control playback from
 * the notification shade, the lock screen, Bluetooth headsets and the system media panel.
 * The player itself lives in [PlayerController] (same process), so the in-app UI and the
 * session always share one queue and one audio stream.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val controller = (application as ZeroApp).container.playerController
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider(
                this,
                { NOTIFICATION_ID },
                CHANNEL_ID,
                R.string.player_notification_channel,
            ).apply {
                setSmallIcon(R.drawable.ic_stat_mutesee)
            },
        )
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val created = MediaSession.Builder(this, SessionPlayer(controller, controller.player))
            .setSessionActivity(sessionActivity)
            .build()
        session = created
        // Without addSession the service does not track the session: no media notification
        // and no foreground playback service.
        addSession(created)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady) {
            stopSelf()
        } else {
            // Keep playing in the background after the app card is swiped away.
            super.onTaskRemoved(rootIntent)
        }
    }

    override fun onDestroy() {
        session?.let { existing ->
            removeSession(existing)
            existing.release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "mutesee_playback"
        const val NOTIFICATION_ID = 1001

        /** Starts (or wakes) the playback service; safe to call repeatedly. */
        fun start(context: Context) {
            runCatching {
                context.startService(Intent(context, PlaybackService::class.java))
            }
        }
    }
}

/**
 * Bridges system transport controls (notification, lock screen, headset buttons) to the
 * app's queue: next/previous walk [PlayerController.queue] instead of ExoPlayer's own
 * single-item playlist, and the commands are only offered when such a song exists.
 */
@OptIn(UnstableApi::class)
private class SessionPlayer(
    private val controller: PlayerController,
    player: Player,
) : androidx.media3.common.ForwardingPlayer(player) {

    override fun getAvailableCommands(): Player.Commands {
        val builder = super.getAvailableCommands().buildUpon()
        if (controller.hasNext) {
            builder.addAll(
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            )
        }
        if (controller.hasPrevious) {
            builder.addAll(
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            )
        }
        return builder.build()
    }

    override fun isCommandAvailable(command: Int): Boolean =
        getAvailableCommands().contains(command)

    override fun seekToNext() {
        controller.skipNext()
    }

    override fun seekToNextMediaItem() {
        controller.skipNext()
    }

    override fun seekToPrevious() {
        controller.skipPrevious()
    }

    override fun seekToPreviousMediaItem() {
        controller.skipPrevious()
    }
}
