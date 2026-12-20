package io.github.vagrant326.atvxmas.core

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * HTTP Digest (RFC 2617, MD5, qop=auth). The challenge is kept and reused with an increasing
 * nonce count, so an animation costs one request per frame instead of two.
 */
class DigestAuth(
    private val user: String,
    private val password: String,
    private val cnonce: () -> String = { randomCnonce() },
) {
    private var challenge: Map<String, String>? = null
    private var nonceCount = 0

    val ready: Boolean get() = challenge != null

    @Synchronized
    fun setChallenge(header: String) {
        challenge = FIELD.findAll(header.replace(Regex("^Digest\\s+", RegexOption.IGNORE_CASE), ""))
            .associate { it.groupValues[1] to it.groupValues[2].ifEmpty { it.groupValues[3] } }
        nonceCount = 0
    }

    @Synchronized
    fun header(method: String, uri: String): String {
        val c = checkNotNull(challenge) { "no digest challenge yet" }
        val realm = c["realm"].orEmpty()
        val nonce = c["nonce"].orEmpty()
        val ha1 = md5("$user:$realm:$password")
        val ha2 = md5("$method:$uri")
        val fields = linkedMapOf("username" to user, "realm" to realm, "nonce" to nonce, "uri" to uri)
        if (c["qop"] != null) {
            val nc = (++nonceCount).toString(16).padStart(8, '0')
            val clientNonce = cnonce()
            fields["qop"] = "auth"
            fields["nc"] = nc
            fields["cnonce"] = clientNonce
            fields["response"] = md5("$ha1:$nonce:$nc:$clientNonce:auth:$ha2")
        } else {
            fields["response"] = md5("$ha1:$nonce:$ha2")
        }
        c["opaque"]?.let { fields["opaque"] = it }
        return "Digest " + fields.entries.joinToString(", ") { (key, value) ->
            if (key == "qop" || key == "nc") "$key=$value" else "$key=\"$value\""
        }
    }

    private companion object {
        val FIELD = Regex("""(\w+)=(?:"([^"]*)"|([^,\s]*))""")
        val random = SecureRandom()

        fun md5(text: String): String =
            MessageDigest.getInstance("MD5").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

        fun randomCnonce(): String = ByteArray(8).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
    }
}
