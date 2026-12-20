package io.github.vagrant326.atvxmas.lights

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.vagrant326.atvxmas.R
import io.github.vagrant326.atvxmas.settings.Preferences
import io.github.vagrant326.atvxmas.tv.AmbilightSnapshot
import io.github.vagrant326.atvxmas.tv.JointSpaceClient
import org.json.JSONObject

/**
 * Drives the Ambilight from a foreground service, so the lights keep going with the app closed,
 * another app (Spotify) in front, or the picture switched off.
 *
 * Whatever ends a show — the stop button, the system killing the service, a TV that stops
 * answering — goes through [restore]. If the process dies before it can, the snapshot stays in
 * [Preferences] and the next start, the next boot or the restart the system grants a sticky
 * service puts it back.
 */
class LightsService : Service() {

    private val lock = Object()
    @Volatile
    private var running = false
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopShow()
                // The worker stops the service once it has restored; with no worker, nobody would.
                if (worker?.isAlive != true) {
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_START -> begin(R.string.notification_running) { show() }
            // A null intent is the system restarting us after killing the process mid-show.
            else -> begin(R.string.notification_restoring) { restoreUntilDone() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopShow()
        // Give the restore a moment; it runs on the worker because it is network I/O.
        worker?.join(6000)
        super.onDestroy()
    }

    private fun begin(text: Int, work: () -> Unit) {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(getString(text)),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        if (worker?.isAlive == true) {
            return
        }
        running = true
        worker = Thread({
            try {
                work()
            } finally {
                state = State.IDLE
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }, "lights").apply { start() }
    }

    private fun stopShow() {
        running = false
        synchronized(lock) {
            lock.notifyAll()
        }
    }

    private fun show() {
        val preferences = Preferences(this)
        val tv = preferences.client()
        if (tv == null) {
            failure = getString(R.string.status_not_paired)
            return
        }
        state = State.STARTING
        failure = null
        try {
            val topology = AmbilightSnapshot.topology(tv)
            check(topology.zoneCount > 0) { "the TV reports no Ambilight zones" }
            // A snapshot left behind by a show that never restored is the user's real setting;
            // taking a new one now would record the previous show's lights instead.
            val original = preferences.snapshot ?: AmbilightSnapshot.capture(tv).also { preferences.snapshot = it }
            if (original.power != "On") {
                tv.post("ambilight/power", JSONObject().put("power", "On").toString())
            }

            state = State.RUNNING
            var beat = 0.0
            var lastTick = SystemClock.elapsedRealtime()
            var lastModeAssert = 0L
            var lastFrame: String? = null
            var failingSince = 0L
            while (running) {
                val now = SystemClock.elapsedRealtime()
                // Accumulated rather than derived from the start time, so changing the speed
                // mid-show changes the tempo instead of jumping the pattern.
                beat += (now - lastTick) / 1000.0 * preferences.speed.beatsPerSecond
                lastTick = now
                try {
                    // Manual mode falls back to the TV's own on source changes and screensavers, so
                    // it is checked and reasserted. Only reasserted when lost: posting it while
                    // already manual is a suspect for the brief blackout seen on the TV.
                    if (now - lastModeAssert > MODE_ASSERT_MS) {
                        if (JSONObject(tv.get("ambilight/mode")).optString("current") != "manual") {
                            tv.post("ambilight/mode", """{"current":"manual"}""")
                            lastFrame = null
                        }
                        lastModeAssert = now
                    }
                    val factor = preferences.brightness.factor
                    val colours = preferences.effect.render(beat, topology.zoneCount, preferences.palette.colours)
                        .map { it.scaled(factor) }
                    val body = topology.cachedJson(colours)
                    if (body != lastFrame) {
                        tv.post("ambilight/cached", body)
                        lastFrame = body
                    }
                    failingSince = 0L
                } catch (problem: Exception) {
                    if (failingSince == 0L) {
                        failingSince = now
                    } else if (now - failingSince > GIVE_UP_MS) {
                        failure = problem.message ?: problem.javaClass.simpleName
                        break
                    }
                }
                synchronized(lock) {
                    if (running) {
                        lock.wait(FRAME_MS)
                    }
                }
            }
        } catch (problem: Exception) {
            failure = problem.message ?: problem.javaClass.simpleName
        } finally {
            state = State.RESTORING
            restore(preferences, tv)
        }
    }

    private fun restore(preferences: Preferences, tv: JointSpaceClient): Boolean {
        val original = preferences.snapshot ?: return true
        val remaining = original.restoreOn(tv)
        preferences.lastRestore = remaining
        if (remaining.isEmpty()) {
            preferences.snapshot = null
        }
        return remaining.isEmpty()
    }

    /**
     * After a boot the TV's API can come up well after the broadcast, so this keeps trying for a
     * while instead of giving up on the first refused connection.
     */
    private fun restoreUntilDone() {
        val preferences = Preferences(this)
        val tv = preferences.client() ?: return
        state = State.RESTORING
        val deadline = SystemClock.elapsedRealtime() + RESTORE_PATIENCE_MS
        while (preferences.snapshot != null && SystemClock.elapsedRealtime() < deadline) {
            if (restore(preferences, tv)) {
                return
            }
            synchronized(lock) {
                lock.wait(10_000)
            }
        }
    }

    private fun notification(text: String): Notification {
        val manager = NotificationManagerCompat.from(this)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.notification_channel))
                .build()
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .build()
    }

    enum class State { IDLE, STARTING, RUNNING, RESTORING }

    companion object {
        private const val ACTION_START = "io.github.vagrant326.atvxmas.START"
        private const val ACTION_STOP = "io.github.vagrant326.atvxmas.STOP"
        private const val ACTION_RESTORE = "io.github.vagrant326.atvxmas.RESTORE"
        private const val CHANNEL = "lights"
        private const val NOTIFICATION_ID = 1
        private const val FRAME_MS = 66L
        private const val MODE_ASSERT_MS = 10_000L
        private const val GIVE_UP_MS = 30_000L
        private const val RESTORE_PATIENCE_MS = 3 * 60_000L

        /** Read by the settings screen; only this service writes them. */
        @Volatile
        var state = State.IDLE
            private set

        @Volatile
        var failure: String? = null
            private set

        fun start(context: Context) = send(context, ACTION_START)

        fun stop(context: Context) {
            context.startService(Intent(context, LightsService::class.java).setAction(ACTION_STOP))
        }

        fun restore(context: Context) = send(context, ACTION_RESTORE)

        private fun send(context: Context, action: String) {
            ContextCompat.startForegroundService(context, Intent(context, LightsService::class.java).setAction(action))
        }
    }
}
