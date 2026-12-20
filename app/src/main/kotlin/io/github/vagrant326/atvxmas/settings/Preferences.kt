package io.github.vagrant326.atvxmas.settings

import android.annotation.SuppressLint
import android.content.Context
import io.github.vagrant326.atvxmas.core.Brightness
import io.github.vagrant326.atvxmas.core.Effect
import io.github.vagrant326.atvxmas.core.Palette
import io.github.vagrant326.atvxmas.core.Speed
import io.github.vagrant326.atvxmas.tv.AmbilightSnapshot
import io.github.vagrant326.atvxmas.tv.JointSpaceClient

/**
 * Read on every frame by the lights service, so a change on the settings screen shows on the
 * wall at once without restarting anything.
 */
class Preferences(context: Context) {

    private val store = context.getSharedPreferences("xmas", Context.MODE_PRIVATE)

    var effect: Effect
        get() = enumOr(store.getString(KEY_EFFECT, null), Effect.FLASH)
        set(value) = store.edit().putString(KEY_EFFECT, value.name).apply()

    var palette: Palette
        get() = enumOr(store.getString(KEY_PALETTE, null), Palette.CLASSIC)
        set(value) = store.edit().putString(KEY_PALETTE, value.name).apply()

    var speed: Speed
        get() = enumOr(store.getString(KEY_SPEED, null), Speed.NORMAL)
        set(value) = store.edit().putString(KEY_SPEED, value.name).apply()

    var brightness: Brightness
        get() = enumOr(store.getString(KEY_BRIGHTNESS, null), Brightness.FULL)
        set(value) = store.edit().putString(KEY_BRIGHTNESS, value.name).apply()

    val host: String? get() = store.getString(KEY_HOST, null)

    fun client(): JointSpaceClient? {
        val host = store.getString(KEY_HOST, null) ?: return null
        val user = store.getString(KEY_DEVICE_ID, null) ?: return null
        val password = store.getString(KEY_AUTH_KEY, null) ?: return null
        return JointSpaceClient(host, user, password)
    }

    @SuppressLint("ApplySharedPref")
    fun savePairing(host: String, deviceId: String, authKey: String) {
        store.edit()
            .putString(KEY_HOST, host)
            .putString(KEY_DEVICE_ID, deviceId)
            .putString(KEY_AUTH_KEY, authKey)
            .commit()
    }

    /**
     * Written with `commit`, not `apply`, and before the first frame is sent: if the process
     * dies mid-show, this is the only record of what the user had, and the next start or boot
     * restores from it instead of snapshotting the lights as if they were the user's settings.
     */
    var snapshot: AmbilightSnapshot?
        get() = store.getString(KEY_SNAPSHOT, null)?.let { AmbilightSnapshot.fromJson(it) }
        @SuppressLint("ApplySharedPref")
        set(value) {
            store.edit().apply {
                if (value == null) {
                    remove(KEY_SNAPSHOT)
                } else {
                    putString(KEY_SNAPSHOT, value.toJson())
                }
            }.commit()
        }

    /** Empty list after a verified restore; the remaining differences after a failed one. */
    var lastRestore: List<String>?
        get() = store.getString(KEY_LAST_RESTORE, null)?.let { stored -> stored.split('\n').filter { it.isNotEmpty() } }
        set(value) = store.edit().putString(KEY_LAST_RESTORE, value?.joinToString("\n")).apply()

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private companion object {
        const val KEY_EFFECT = "effect"
        const val KEY_PALETTE = "palette"
        const val KEY_SPEED = "speed"
        const val KEY_BRIGHTNESS = "brightness"
        const val KEY_HOST = "host"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_AUTH_KEY = "auth_key"
        const val KEY_SNAPSHOT = "snapshot"
        const val KEY_LAST_RESTORE = "last_restore"
    }
}
