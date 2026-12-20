package io.github.vagrant326.atvxmas.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PairingSignatureTest {

    // Produced by the console proof of concept, whose pairing worked against the TV.
    @Test
    fun `agrees with the implementation that paired successfully`() {
        assertEquals("N2EzYWVmNDU0M2QxOWNjY2UxYjg2NTQ5N2YwODhkYjhlYjFlNzE2OA==", PairingSignature.sign("12345", "1234"))
    }
}
