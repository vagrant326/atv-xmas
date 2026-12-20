package io.github.vagrant326.atvxmas.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * The programmes of a classic eight-function light-string controller, plus a few that only RGB
 * zones can do. [render] is a pure function of time, so an effect can be tested, and a frame
 * that does not change can be skipped instead of resent.
 *
 * [beat] is seconds multiplied by the chosen [Speed]. Every effect works with a single-colour
 * palette too, the way a monochrome string still has all its programmes.
 */
enum class Effect {
    STEADY {
        override fun render(beat: Double, zones: Int, palette: List<Rgb>) =
            List(zones) { palette[it % palette.size] }
    },

    FLASH {
        override fun render(beat: Double, zones: Int, palette: List<Rgb>): List<Rgb> {
            val cycle = alternating(palette)
            val shift = floor(beat).toInt()
            val sinceSwap = beat - shift
            // A hard red-to-green swap of every zone at once blacked the whole Ambilight out for
            // an instant on the TV, which no programme with gradual or partial changes did. So
            // the swap is a blend short enough to still read as a flash.
            if (sinceSwap < SWAP_BEATS && shift > 0) {
                val t = sinceSwap / SWAP_BEATS
                return List(zones) { cycle[(it + shift - 1) % cycle.size].mix(cycle[(it + shift) % cycle.size], t) }
            }
            return List(zones) { cycle[(it + shift) % cycle.size] }
        }
    },

    WAVES {
        override fun render(beat: Double, zones: Int, palette: List<Rgb>) = List(zones) {
            val level = 0.5 + 0.5 * sin(2 * PI * (it / 6.0 - beat * 0.5))
            palette[it % palette.size].scaled(0.1 + 0.9 * level)
        }
    },

    SEQUENTIAL {
        override fun render(beat: Double, zones: Int, palette: List<Rgb>): List<Rgb> {
            val groups = max(palette.size, 2)
            val step = floor(beat * 1.5).toInt() % (2 * groups)
            return List(zones) {
                val group = it % groups
                val lit = if (step < groups) group <= step else group > step - groups
                if (lit) palette[it % palette.size] else Rgb.OFF
            }
        }
    },

    SLOW_GLOW {
        override fun render(beat: Double, zones: Int, palette: List<Rgb>): List<Rgb> {
            val groups = max(palette.size, 2)
            return List(zones) {
                val level = 0.5 - 0.5 * cos(2 * PI * (beat / 4 - (it % groups).toDouble() / groups))
                palette[it % palette.size].scaled(level)
            }
        }
    },

    CHASE {
        override fun render(beat: Double, zones: Int, palette: List<Rgb>): List<Rgb> {
            val cycle = palette + Rgb.OFF
            val shift = floor(beat * 3).toInt()
            return List(zones) { cycle[Math.floorMod(it - shift, cycle.size)] }
        }
    },

    BREATHE {
        override fun render(beat: Double, zones: Int, palette: List<Rgb>): List<Rgb> {
            val level = 0.03 + 0.97 * (0.5 - 0.5 * cos(2 * PI * beat / 4))
            return List(zones) { palette[it % palette.size].scaled(level) }
        }
    },

    TWINKLE {
        override fun render(beat: Double, zones: Int, palette: List<Rgb>) = List(zones) {
            val rate = 0.3 + 0.5 * noise(it, 1)
            val pulse = max(0.0, sin(2 * PI * (beat * rate + noise(it, 2)))).pow(4)
            palette[it % palette.size].scaled(0.12 + 0.88 * pulse)
        }
    },

    CROSSFADE {
        override fun render(beat: Double, zones: Int, palette: List<Rgb>): List<Rgb> {
            val cycle = alternating(palette)
            val position = beat / 3
            val step = floor(position).toInt()
            val t = position - step
            val eased = t * t * (3 - 2 * t)
            return List(zones) {
                cycle[(it + step) % cycle.size].mix(cycle[(it + step + 1) % cycle.size], eased)
            }
        }
    },

    RAINBOW {
        override fun render(beat: Double, zones: Int, palette: List<Rgb>) =
            List(zones) { Rgb.hsv(it.toDouble() / zones + beat * 0.1, 1.0, 1.0) }
    },

    COMBINATION {
        override fun render(beat: Double, zones: Int, palette: List<Rgb>): List<Rgb> {
            val programmes = entries.filter { it != COMBINATION }
            val current = programmes[floor(beat / SEGMENT_BEATS).toInt() % programmes.size]
            return current.render(beat, zones, palette)
        }
    },
    ;

    abstract fun render(beat: Double, zones: Int, palette: List<Rgb>): List<Rgb>

    fun next(): Effect = entries[(ordinal + 1) % entries.size]

    private companion object {
        const val SEGMENT_BEATS = 16.0
        const val SWAP_BEATS = 0.12

        /** A single colour alternates with darkness, otherwise it would have nothing to swap with. */
        fun alternating(palette: List<Rgb>) = if (palette.size == 1) palette + Rgb.OFF else palette

        /** Stable per zone, so a twinkling zone keeps its own rhythm instead of flickering at random. */
        fun noise(zone: Int, salt: Int): Double {
            val mixed = (zone * 73856093) xor (salt * 19349663)
            return (mixed and 0xFFFF) / 65535.0
        }
    }
}
