package io.github.vagrant326.atvxmas.core

import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * `auth_signature` for `POST /6/pair/grant`: the hex digest of an HMAC-SHA1, then base64 of that
 * hex text (not of the raw digest). The key is the one the Philips remote app ships with, as
 * published by the pylips project.
 */
object PairingSignature {
    private val SECRET = Base64.getDecoder().decode(
        "ZmVay1EQVFOaZhwQ4Kv81ypLAZNczV9sG4KkseXWn1NEk6cXmPKO/MCa9sryslvLCFMnNe4Z4CPXzToowvhHvA=="
    )

    fun sign(timestamp: String, pin: String): String {
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(SECRET, "HmacSHA1")) }
        val hex = mac.doFinal("$timestamp$pin".toByteArray()).joinToString("") { "%02x".format(it) }
        return Base64.getEncoder().encodeToString(hex.toByteArray())
    }
}
