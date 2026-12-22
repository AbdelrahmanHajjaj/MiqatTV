package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WidgetFitTest {
    private fun shown(layout: String, width: Int, height: Int, format: String = "auto", text: Float = 1f) =
        WidgetFit.presentation(layout, format, width, height, text)

    @Test
    fun theTimetableChangesShapeInsteadOfDisappearing() {
        assertEquals(WidgetFit.LIST, shown("day", 280, 330))
        assertEquals(WidgetFit.LIST, shown("day", 160, 400))
        assertEquals(WidgetFit.GRID, shown("day", 280, 200))
        assertEquals(WidgetFit.STRIP, shown("day", 500, 140))
        assertEquals(WidgetFit.STRIP, shown("day", 800, 330))
        assertEquals(WidgetFit.PAIR, shown("day", 340, 90))
        assertEquals(WidgetFit.PAIR_TALL, shown("day", 120, 260))
        assertEquals(WidgetFit.NEXT, shown("day", 80, 80))
    }

    @Test
    fun chosenTypesKeepTheirContent() {
        for (size in listOf(40 to 40, 340 to 80, 400 to 300, 700 to 200)) {
            assertEquals(WidgetFit.NEXT, shown("next", size.first, size.second, "one"))
            assertEquals(WidgetFit.NEXT, shown("next", size.first, size.second, "wide"))
        }
        assertEquals(WidgetFit.PAIR, shown("next", 250, 70, "pair"))
        assertEquals(WidgetFit.PAIR_TALL, shown("next", 300, 300, "pair"))
        assertEquals(WidgetFit.NEXT, shown("next", 80, 80, "pair"))
        assertEquals(WidgetFit.STRIP, shown("strip", 400, 300))
        assertEquals(WidgetFit.LIST, shown("strip", 280, 400))
    }

    @Test
    fun theCircleUsesTheSpaceBesideIt() {
        assertEquals(WidgetFit.CIRCLE, shown("circle", 160, 160))
        assertEquals(WidgetFit.PAIR, shown("circle", 400, 90))
        assertEquals(WidgetFit.PAIR_TALL, shown("circle", 110, 260))
        assertEquals(WidgetFit.NEXT, shown("circle", 40, 40))
        assertEquals(WidgetFit.CIRCLE, shown("circle", 0, 0))
        assertEquals(WidgetFit.CIRCLE_ROW, shown("circle", 340, 160))
        assertEquals(WidgetFit.CIRCLE_COLUMN, shown("circle", 160, 340))
        assertEquals(6, WidgetFit.rows(160, 1f))
        assertEquals(3, WidgetFit.rows(70, 1f))
    }

    @Test
    fun textGrowsWithTheWidget() {
        for (type in listOf("day", "strip", "next", "circle")) for (width in 40..900 step 20) for (height in 40..900 step 20) {
            val fit = shown(type, width, height)
            val scale = WidgetFit.scale(fit, width, height, 1f)
            assertTrue(scale in (if (fit == WidgetFit.GRID) 0.8f else 1f)..3f)
            assertTrue(WidgetFit.scale(fit, width * 2, height * 2, 1f) >= scale)
        }
        assertEquals(2f, WidgetFit.scale(WidgetFit.LIST, 440, 600, 1f))
    }

    @Test
    fun largerTextNeedsMoreRoom() {
        assertEquals(WidgetFit.LIST, shown("day", 280, 330, text = 1f))
        assertEquals(WidgetFit.NEXT, shown("day", 200, 200, text = 2f))
    }
}
