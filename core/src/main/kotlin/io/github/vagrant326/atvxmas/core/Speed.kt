package io.github.vagrant326.atvxmas.core

enum class Speed(val beatsPerSecond: Double) {
    SLOW(0.5),
    NORMAL(1.0),
    FAST(2.0),
    ;

    fun next(): Speed = entries[(ordinal + 1) % entries.size]
}
