package io.github.vagrant326.atvxmas.core

/**
 * Zone counts per side as `GET /6/ambilight/topology` reports them. These are zones, not LEDs:
 * the 55OLED856 has 19 of them in total.
 *
 * Effects see the zones as one clockwise ring — left, top, right, bottom — so a pattern runs
 * round the corners instead of jumping. The API numbers the bottom from the left, which is
 * against that ring, so the bottom is written out reversed; the other three sides already run
 * clockwise, as seen on the TV.
 */
data class Topology(val left: Int, val top: Int, val right: Int, val bottom: Int) {

    val zoneCount: Int get() = left + top + right + bottom

    /**
     * The body of `POST /6/ambilight/cached`. Sides with no zones are left out: a side present
     * but empty is what made the TV answer 500 in the first console test.
     */
    fun cachedJson(colours: List<Rgb>): String {
        require(colours.size == zoneCount) { "expected $zoneCount colours, got ${colours.size}" }
        val sides = listOf("left" to left, "top" to top, "right" to right, "bottom" to bottom)
        var index = 0
        val body = StringBuilder("{\"layer1\":{")
        var firstSide = true
        for ((side, count) in sides) {
            if (count == 0) {
                continue
            }
            if (!firstSide) {
                body.append(',')
            }
            firstSide = false
            body.append('"').append(side).append("\":{")
            val ring = colours.subList(index, index + count).let { if (side == "bottom") it.reversed() else it }
            index += count
            for (zone in 0 until count) {
                val c = ring[zone]
                if (zone > 0) {
                    body.append(',')
                }
                body.append("\"$zone\":{\"r\":${c.r},\"g\":${c.g},\"b\":${c.b}}")
            }
            body.append('}')
        }
        return body.append("}}").toString()
    }
}
