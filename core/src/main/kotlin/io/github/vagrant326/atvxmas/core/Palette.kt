package io.github.vagrant326.atvxmas.core

// Ambilight is far brighter than the panel behind it and casts on a wall, so the "white" and
// "gold" here are tuned for how they land on paint, not for how they look as hex values.
enum class Palette(val colours: List<Rgb>) {
    CLASSIC(listOf(Rgb(255, 0, 0), Rgb(0, 255, 0))),
    CLASSIC_GOLD(listOf(Rgb(255, 0, 0), Rgb(0, 255, 0), Rgb(255, 140, 0))),
    MULTICOLOUR(listOf(Rgb(255, 0, 0), Rgb(0, 255, 0), Rgb(0, 60, 255), Rgb(255, 170, 0))),
    WARM_WHITE(listOf(Rgb(255, 150, 60))),
    FROST(listOf(Rgb(0, 90, 255), Rgb(200, 220, 255))),
    ;

    fun next(): Palette = entries[(ordinal + 1) % entries.size]
}
