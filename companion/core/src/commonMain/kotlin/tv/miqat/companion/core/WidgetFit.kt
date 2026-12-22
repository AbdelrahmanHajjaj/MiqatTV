package tv.miqat.companion.core

/**
 * Chooses what a home-screen widget shows at the size the launcher gives it, and how large to draw it.
 * Sizes are in dp. `text` is the system font scale multiplied by the widget's own text size.
 */
object WidgetFit {
    /** The next prayer on its own: stacked, or on one line when there is room. */
    const val NEXT = "next"
    /** The next two prayers either side of the countdown, or stacked around it. */
    const val PAIR = "pair"
    const val PAIR_TALL = "pair-tall"
    /** The day as a list, as two columns, or as one row. */
    const val LIST = "list"
    const val GRID = "grid"
    const val STRIP = "strip"
    /** The countdown circle alone, or with the day beside or below it. */
    const val CIRCLE = "circle"
    const val CIRCLE_ROW = "circle-row"
    const val CIRCLE_COLUMN = "circle-column"

    private const val LARGEST = 3f
    /** A strip this tall has space for the next prayer above its cells. */
    private const val STRIP_HEADER = 180

    fun presentation(layout: String, format: String, width: Int, height: Int, text: Float): String {
        if (layout == "circle") return circle(width, height, text)
        val fixed = layout == "next" && format != "auto"
        if (width <= 0 || height <= 0) return when {
            fixed && format == "pair" -> PAIR
            layout == "day" -> LIST
            layout == "strip" -> STRIP
            else -> NEXT
        }
        if (fixed) return if (format == "pair") pair(width, height, text, 240) else NEXT
        val strip = width >= 360 * text && height >= 110 * text
        return when {
            strip && width >= height * (if (layout == "strip") 1.2f else 1.9f) -> STRIP
            width >= 150 * text && height >= listHeight(text) -> LIST
            width >= 240 * text && height >= 190 * text -> GRID
            strip -> STRIP
            else -> pair(width, height, text, 300)
        }
    }

    private fun listHeight(text: Float) = 80 + 220 * text

    private fun pair(width: Int, height: Int, text: Float, least: Int): String = when {
        width >= least && height >= (if (least < 300) 64 else 80) && width >= height * 1.5f -> PAIR
        width >= 104 * text && height >= 220 * text -> PAIR_TALL
        else -> NEXT
    }

    private fun circle(width: Int, height: Int, text: Float): String {
        if (width <= 0 || height <= 0) return CIRCLE
        val side = minOf(width, height)
        val spare = maxOf(width, height) - side
        return when {
            // Too thin for a readable circle: the pair keeps the countdown ring.
            side < 64 || side < 100 && spare >= side -> pair(width, height, text, 240)
            width > height && spare >= 150 * text -> CIRCLE_ROW
            height > width && spare >= 60 * text && width >= 140 * text -> CIRCLE_COLUMN
            height >= width * 2 -> pair(width, height, text, 240)
            else -> CIRCLE
        }
    }

    /** True when a strip also names the next prayer above its cells. */
    fun stripHeader(height: Int, text: Float): Boolean = height >= STRIP_HEADER * text

    /** True when both columns of the grid have room for icons. */
    fun gridIcons(width: Int, text: Float): Boolean = width >= 370 * text

    /** How much larger than its smallest comfortable size a presentation can be drawn. A narrow grid shrinks a little. */
    fun scale(presentation: String, width: Int, height: Int, text: Float): Float {
        if (width <= 0 || height <= 0) return 1f
        val natural = when (presentation) {
            PAIR -> 320f to 100f
            PAIR_TALL -> 130f to 240f
            LIST -> (if (width >= 200 * text) 220 * text else 150 * text) to listHeight(text)
            GRID -> (if (gridIcons(width, text)) 370 * text else 290 * text) to 190 * text
            STRIP -> 360 * text to (if (stripHeader(height, text)) STRIP_HEADER * text else 125 * text)
            CIRCLE, CIRCLE_ROW, CIRCLE_COLUMN -> 160f to 160f
            else -> 160f to 100f
        }
        return minOf(width / natural.first, height / natural.second)
            .coerceIn(if (presentation == GRID) 0.8f else 1f, LARGEST)
    }

    /** Rows that fit beside or below the countdown circle: the whole day, or the prayers after the next one. */
    fun rows(height: Int, text: Float): Int {
        val rows = (height / (22 * text)).toInt()
        return if (rows >= 6) 6 else rows.coerceIn(0, 4)
    }
}
