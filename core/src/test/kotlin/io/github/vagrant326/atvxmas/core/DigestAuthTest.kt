package io.github.vagrant326.atvxmas.core

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DigestAuthTest {

    @Test
    fun `matches the worked example in RFC 2617`() {
        val auth = DigestAuth("Mufasa", "Circle Of Life", cnonce = { "0a4f113b" })
        auth.setChallenge(
            """Digest realm="testrealm@host.com", qop="auth,auth-int", """ +
                """nonce="dcd98b7102dd2f0e8b11d0f600bfb0c093", opaque="5ccc069c403ebaf9f0171e9517f40e41""""
        )

        val header = auth.header("GET", "/dir/index.html")

        assertTrue(header.contains("""response="6629fae49393a05397450978507c4ef1""""), header)
        assertTrue(header.contains("nc=00000001"), header)
        assertTrue(header.contains("""opaque="5ccc069c403ebaf9f0171e9517f40e41""""), header)
    }

    @Test
    fun `counts nonces up while the challenge is reused`() {
        val auth = DigestAuth("u", "p", cnonce = { "c" })
        auth.setChallenge("""Digest realm="r", nonce="n", qop="auth"""")

        auth.header("POST", "/6/ambilight/cached")
        val second = auth.header("POST", "/6/ambilight/cached")

        assertTrue(second.contains("nc=00000002"), second)
    }
}
