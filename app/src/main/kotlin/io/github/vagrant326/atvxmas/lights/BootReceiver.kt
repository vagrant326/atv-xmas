package io.github.vagrant326.atvxmas.lights

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.vagrant326.atvxmas.settings.Preferences

/**
 * Puts the user's Ambilight back after the two ways a show can end without running its own
 * restore: the TV losing power, and an update replacing the app mid-show. Both broadcasts may
 * start a foreground service, unlike an activity, which the system silently refuses.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val relevant = intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (relevant && Preferences(context).snapshot != null) {
            LightsService.restore(context)
        }
    }
}
