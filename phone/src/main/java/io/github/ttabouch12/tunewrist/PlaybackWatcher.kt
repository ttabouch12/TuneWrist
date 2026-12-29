package io.github.ttabouch12.tunewrist

import android.content.ComponentName
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.service.notification.NotificationListenerService
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat

/**
 * Optional: notices music that starts while the watch app is closed, for the watch face, the tile and auto-open.
 * It is a notification listener only because Android requires that to see other apps' players;
 * it never reads notifications.
 */
class PlaybackWatcher : NotificationListenerService() {
    private val sessions by lazy { getSystemService(MediaSessionManager::class.java) }
    private val changed = MediaSessionManager.OnActiveSessionsChangedListener { follow(it) }

    override fun onListenerConnected() {
        val me = ComponentName(this, PlaybackWatcher::class.java)
        sessions.addOnActiveSessionsChangedListener(changed, me)
        follow(sessions.getActiveSessions(me))
    }

    override fun onListenerDisconnected() = sessions.removeOnActiveSessionsChangedListener(changed)

    private fun follow(all: List<MediaController>?) {
        val pkg = Music.service(this)?.packageName
        val token = all?.firstOrNull { it.packageName == pkg }?.sessionToken
        if (token != null) Music.borrowed = false
        Mirror.follow(this, token?.let { MediaControllerCompat(this, MediaSessionCompat.Token.fromToken(it)) })
    }
}
