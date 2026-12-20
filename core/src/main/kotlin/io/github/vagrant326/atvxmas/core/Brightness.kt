package io.github.vagrant326.atvxmas.core

enum class Brightness(val factor: Double) {
    FULL(1.0),
    MEDIUM(0.55),
    LOW(0.25),
    ;

    fun next(): Brightness = entries[(ordinal + 1) % entries.size]
}
