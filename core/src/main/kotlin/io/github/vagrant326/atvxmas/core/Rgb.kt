package io.github.vagrant326.atvxmas.core

import kotlin.math.floor
import kotlin.math.roundToInt

data class Rgb(val r: Int, val g: Int, val b: Int) {

    fun scaled(factor: Double): Rgb {
        val f = factor.coerceIn(0.0, 1.0)
        return Rgb((r * f).roundToInt(), (g * f).roundToInt(), (b * f).roundToInt())
    }

    fun mix(other: Rgb, amount: Double): Rgb {
        val t = amount.coerceIn(0.0, 1.0)
        return Rgb(
            (r + (other.r - r) * t).roundToInt(),
            (g + (other.g - g) * t).roundToInt(),
            (b + (other.b - b) * t).roundToInt(),
        )
    }

    companion object {
        val OFF = Rgb(0, 0, 0)

        /** [hue] in turns, so 0.0 and 1.0 are both red. */
        fun hsv(hue: Double, saturation: Double, value: Double): Rgb {
            val h = (hue - floor(hue)) * 6
            val sector = h.toInt()
            val f = h - sector
            val p = value * (1 - saturation)
            val q = value * (1 - saturation * f)
            val t = value * (1 - saturation * (1 - f))
            val (r, g, b) = when (sector) {
                0 -> Triple(value, t, p)
                1 -> Triple(q, value, p)
                2 -> Triple(p, value, t)
                3 -> Triple(p, q, value)
                4 -> Triple(t, p, value)
                else -> Triple(value, p, q)
            }
            return Rgb((r * 255).roundToInt(), (g * 255).roundToInt(), (b * 255).roundToInt())
        }
    }
}
