package io.github.vagrant326.atvxmas.tv

import android.annotation.SuppressLint
import io.github.vagrant326.atvxmas.core.DigestAuth
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * The TV's JointSpace API, reached from the TV itself. HTTPS on 1926 with a self-signed
 * certificate and digest auth from PIN pairing — the same protocol the console proof of concept
 * used from a laptop.
 */
class JointSpaceClient(val host: String, user: String = "", password: String = "") {

    private val digest = DigestAuth(user, password)

    fun get(path: String): String = send("GET", path, null, authenticated = true)

    fun post(path: String, body: String): String = send("POST", path, body, authenticated = true)

    fun postUnauthenticated(path: String, body: String): String = send("POST", path, body, authenticated = false)

    private fun send(method: String, path: String, body: String?, authenticated: Boolean): String {
        val uri = "/6/$path"
        var response = exchange(method, uri, body, if (authenticated && digest.ready) digest.header(method, uri) else null)
        if (response.code == HttpURLConnection.HTTP_UNAUTHORIZED && authenticated) {
            digest.setChallenge(response.challenge)
            response = exchange(method, uri, body, digest.header(method, uri))
        }
        if (response.code !in 200..299) {
            throw IOException("$method $uri → HTTP ${response.code} ${response.body.take(120)}")
        }
        return response.body
    }

    private fun exchange(method: String, uri: String, body: String?, authorization: String?): Response {
        val connection = URL("https", host, PORT, uri).openConnection() as HttpsURLConnection
        connection.sslSocketFactory = TRUSTING_FACTORY
        // The certificate is self-signed and names no host we could check against, so the one
        // thing verified is that we are still talking to the address we chose.
        connection.setHostnameVerifier { hostname, _ -> hostname == host }
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.requestMethod = method
        if (authorization != null) {
            connection.setRequestProperty("Authorization", authorization)
        }
        if (body != null) {
            val bytes = body.toByteArray()
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
        }
        val code = connection.responseCode
        val stream = if (code >= 400) connection.errorStream else connection.inputStream
        // Read to the end even when unused, so the connection goes back to the pool: at fifteen
        // frames a second a fresh TLS handshake per frame is most of the budget.
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        return Response(code, text, connection.getHeaderField("WWW-Authenticate").orEmpty())
    }

    private class Response(val code: Int, val body: String, val challenge: String)

    companion object {
        const val PORT = 1926
        private const val TIMEOUT_MS = 4000

        /**
         * Loopback first, then the TV's own network addresses, in case the API is bound only to
         * the LAN interface. `/6/system` answers without auth, so it identifies the API cheaply.
         */
        fun locate(): String? {
            val candidates = mutableListOf("127.0.0.1")
            runCatching {
                for (network in NetworkInterface.getNetworkInterfaces()) {
                    for (address in network.inetAddresses) {
                        if (address is Inet4Address && !address.isLoopbackAddress) {
                            candidates += address.hostAddress.orEmpty()
                        }
                    }
                }
            }
            return candidates.firstOrNull { runCatching { JointSpaceClient(it).send("GET", "system", null, false) }.isSuccess }
        }

        @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
        private val TRUSTING_FACTORY: SSLSocketFactory = SSLContext.getInstance("TLS").apply {
            // The TV's certificate is self-signed and differs per set, so there is no CA to pin.
            // Used only by this client, whose traffic stays on the TV or the home network.
            val trustAll = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            init(null, arrayOf(trustAll), null)
        }.socketFactory
    }
}
