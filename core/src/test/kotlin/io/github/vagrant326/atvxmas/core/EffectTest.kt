package io.github.vagrant326.atvxmas.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.api.Test

class EffectTest {

    private val red = Rgb(255, 0, 0)
    private val green = Rgb(0, 255, 0)
    private val zones = 19

    @Test
    fun `flash alternates red and green and swaps them every beat`() {
        val first = Effect.FLASH.render(0.2, 4, listOf(red, green))
        val second = Effect.FLASH.render(1.2, 4, listOf(red, green))

        assertEquals(listOf(red, green, red, green), first)
        assertEquals(listOf(green, red, green, red), second)
    }

    @Test
    fun `flash blends through the swap instead of jumping`() {
        val midSwap = Effect.FLASH.render(1.03, 2, listOf(red, green))

        assertEquals(listOf(red.mix(green, 0.25), green.mix(red, 0.25)), midSwap)
    }

    @Test
    fun `a single colour flashes against darkness`() {
        assertEquals(listOf(red, Rgb.OFF, red), Effect.FLASH.render(0.0, 3, listOf(red)))
    }

    @Test
    fun `breathe goes fully dark and fully bright`() {
        val dark = Effect.BREATHE.render(0.0, 1, listOf(red)).single()
        val bright = Effect.BREATHE.render(2.0, 1, listOf(red)).single()

        assertTrue(dark.r < 15, "$dark")
        assertEquals(red, bright)
    }

    @Test
    fun `combination moves on to another programme`() {
        val early = Effect.COMBINATION.render(1.0, zones, Palette.CLASSIC.colours)
        val later = Effect.COMBINATION.render(17.0, zones, Palette.CLASSIC.colours)

        assertEquals(Effect.STEADY.render(1.0, zones, Palette.CLASSIC.colours), early)
        assertEquals(Effect.FLASH.render(17.0, zones, Palette.CLASSIC.colours), later)
    }

    @Test
    fun `steady never changes`() {
        assertEquals(
            Effect.STEADY.render(0.0, zones, Palette.CLASSIC.colours),
            Effect.STEADY.render(99.5, zones, Palette.CLASSIC.colours),
        )
    }

    @ParameterizedTest
    @EnumSource(Effect::class)
    fun `every programme fills every zone with a valid colour`(effect: Effect) {
        for (palette in Palette.entries) {
            for (beat in listOf(0.0, 0.37, 5.5, 123.25)) {
                val frame = effect.render(beat, zones, palette.colours)
                assertEquals(zones, frame.size)
                assertTrue(frame.all { c -> listOf(c.r, c.g, c.b).all { it in 0..255 } }, "$effect $palette $beat")
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Effect::class, names = ["STEADY"], mode = EnumSource.Mode.EXCLUDE)
    fun `every other programme actually moves`(effect: Effect) {
        // Long enough to reach the second segment of COMBINATION, which opens with STEADY.
        val frames = (0 until 40).map { effect.render(it * 0.7, zones, Palette.CLASSIC.colours) }.toSet()
        assertNotEquals(1, frames.size, "$effect")
    }
}
