package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppearanceDraftTest {
    @Test fun customizingKeepsPresetAndArtworkIndependent() {
        val preset = AppearanceDraft("mihrab", "mihrab", "solid").pickPreset("ember", "theme")
        assertTrue(preset.matchesPreset("dunes"))
        val edited = preset.pickTheme("forest", "dunes")
        assertEquals(AppearanceDraft("ember", "forest", "dunes"), edited)
        assertFalse(edited.matchesPreset("dunes"))
        assertEquals(AppearanceDraft("ember", "forest", "solid"), edited.pickBackground("solid"))
        assertEquals(AppearanceDraft("ember", "ember", "dunes"), edited.pickPreset("ember", "dunes"))
    }

    @Test fun carouselFillsBothEdges() {
        assertEquals(0, AppearanceCarousel.start(0, 7))
        assertEquals(2, AppearanceCarousel.start(3, 7))
        assertEquals(4, AppearanceCarousel.start(6, 7))
        assertEquals(0, AppearanceCarousel.start(1, 2))
    }
}
