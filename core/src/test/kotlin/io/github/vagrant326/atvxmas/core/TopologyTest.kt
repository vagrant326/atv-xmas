package io.github.vagrant326.atvxmas.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TopologyTest {

    @Test
    fun `numbers zones continuously around the frame`() {
        val topology = Topology(left = 1, top = 2, right = 1, bottom = 0)
        val colours = listOf(Rgb(1, 0, 0), Rgb(2, 0, 0), Rgb(3, 0, 0), Rgb(4, 0, 0))

        assertEquals(
            """{"layer1":{"left":{"0":{"r":1,"g":0,"b":0}},"top":{"0":{"r":2,"g":0,"b":0},"1":{"r":3,"g":0,"b":0}},"right":{"0":{"r":4,"g":0,"b":0}}}}""",
            topology.cachedJson(colours),
        )
    }

    @Test
    fun `walks the bottom from right to left so the ring stays continuous`() {
        val topology = Topology(left = 1, top = 1, right = 1, bottom = 3)
        val colours = (1..6).map { Rgb(it, 0, 0) }

        val json = topology.cachedJson(colours)

        assertTrue(
            json.endsWith(""""bottom":{"0":{"r":6,"g":0,"b":0},"1":{"r":5,"g":0,"b":0},"2":{"r":4,"g":0,"b":0}}}}"""),
            json,
        )
    }

    @Test
    fun `leaves out sides that have no zones`() {
        val json = Topology(left = 1, top = 0, right = 1, bottom = 0).cachedJson(listOf(Rgb.OFF, Rgb.OFF))

        assertFalse(json.contains("top"))
        assertFalse(json.contains("bottom"))
    }
}
