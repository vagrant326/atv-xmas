package io.github.vagrant326.atvxmas.tv

import io.github.vagrant326.atvxmas.core.Topology
import org.json.JSONArray
import org.json.JSONObject

/**
 * The user's own Ambilight settings, taken before the lights change anything and put back
 * afterwards. Restoring is checked by reading the TV back, never assumed from a 200.
 */
data class AmbilightSnapshot(val power: String, val mode: String, val configuration: String) {

    fun toJson(): String = JSONObject()
        .put("power", power)
        .put("mode", mode)
        .put("configuration", JSONObject(configuration))
        .toString()

    /** Returns what still differs; empty means the TV was read back and matches. */
    fun restoreOn(tv: JointSpaceClient, attempts: Int = 3): List<String> {
        var remaining = listOf("no answer from the TV")
        repeat(attempts) {
            remaining = runCatching {
                try {
                    tv.post("ambilight/currentconfiguration", configuration)
                } catch (rejected: Exception) {
                    tv.post("ambilight/currentconfiguration", withoutDisplayKeys(JSONObject(configuration)).toString())
                }
                tv.post("ambilight/mode", JSONObject().put("current", mode).toString())
                // Last, because applying a configuration can switch Ambilight on.
                tv.post("ambilight/power", JSONObject().put("power", power).toString())
                // The TV applies settings asynchronously; reading back at once can still show the lights.
                Thread.sleep(700)
                differencesFrom(capture(tv))
            }.getOrElse { listOf(it.message ?: it.javaClass.simpleName) }
            if (remaining.isEmpty()) {
                return remaining
            }
            Thread.sleep(1500)
        }
        return remaining
    }

    private fun differencesFrom(now: AmbilightSnapshot): List<String> {
        val found = mutableListOf<String>()
        if (now.power != power) {
            found += "power: ${now.power} ≠ $power"
        }
        if (now.mode != mode) {
            found += "mode: ${now.mode} ≠ $mode"
        }
        if (canonical(withoutDisplayKeys(JSONObject(now.configuration))) != canonical(withoutDisplayKeys(JSONObject(configuration)))) {
            found += "style: ${now.configuration} ≠ $configuration"
        }
        return found
    }

    companion object {

        fun capture(tv: JointSpaceClient) = AmbilightSnapshot(
            power = JSONObject(tv.get("ambilight/power")).getString("power"),
            mode = JSONObject(tv.get("ambilight/mode")).getString("current"),
            configuration = tv.get("ambilight/currentconfiguration"),
        )

        fun fromJson(json: String): AmbilightSnapshot {
            val stored = JSONObject(json)
            return AmbilightSnapshot(
                power = stored.getString("power"),
                mode = stored.getString("mode"),
                configuration = stored.getJSONObject("configuration").toString(),
            )
        }

        /**
         * This TV answers `{"layers":"1","left":3,"top":7,...}`; the field names pylips documents
         * (`numberOfLeft`…) are read as a fallback for other models.
         */
        fun topology(tv: JointSpaceClient): Topology {
            val json = JSONObject(tv.get("ambilight/topology"))
            fun side(name: String) = json.optInt(name, json.optInt("numberOf" + name.replaceFirstChar { it.uppercase() }, 0))
            return Topology(side("left"), side("top"), side("right"), side("bottom"))
        }

        // The TV returns this display label next to menuSetting; it is not part of the setting.
        private fun withoutDisplayKeys(config: JSONObject) = config.apply { remove("stringValue") }

        private fun canonical(value: Any?): Any? = when (value) {
            is JSONObject -> value.keys().asSequence().associateWith { canonical(value.get(it)) }.toSortedMap()
            is JSONArray -> (0 until value.length()).map { canonical(value.get(it)) }
            else -> value
        }
    }
}
