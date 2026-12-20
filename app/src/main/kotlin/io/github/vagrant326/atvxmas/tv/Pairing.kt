package io.github.vagrant326.atvxmas.tv

import io.github.vagrant326.atvxmas.core.PairingSignature
import java.io.IOException
import java.security.SecureRandom
import org.json.JSONArray
import org.json.JSONObject

/**
 * One pairing attempt: [request] makes the TV show a PIN, [grant] sends it back. Afterwards
 * [deviceId] and [authKey] are the digest credentials for every other call.
 */
class Pairing(val host: String) {

    val deviceId: String = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    var authKey: String = ""
        private set
    private var timestamp: Any = ""

    fun request() {
        val body = JSONObject()
            .put("device", device())
            .put("scope", JSONArray(listOf("read", "write", "control")))
        val answer = JSONObject(JointSpaceClient(host).postUnauthenticated("pair/request", body.toString()))
        if (answer.optString("error_id") != "SUCCESS") {
            throw IOException("pair/request: $answer")
        }
        authKey = answer.getString("auth_key")
        timestamp = answer.get("timestamp")
    }

    fun grant(pin: String) {
        val auth = JSONObject()
            .put("auth_AppId", "1")
            .put("pin", pin)
            .put("auth_timestamp", timestamp)
            .put("auth_signature", PairingSignature.sign(timestamp.toString(), pin))
        JointSpaceClient(host, deviceId, authKey).post(
            "pair/grant",
            JSONObject().put("auth", auth).put("device", device()).toString(),
        )
    }

    private fun device() = JSONObject()
        .put("device_name", "atv-xmas")
        .put("device_os", "Android")
        .put("app_name", "atv-xmas")
        .put("type", "native")
        .put("app_id", "io.github.vagrant326.atvxmas")
        .put("id", deviceId)
}
