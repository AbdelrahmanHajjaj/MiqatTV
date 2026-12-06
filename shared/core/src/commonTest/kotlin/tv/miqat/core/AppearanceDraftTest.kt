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

    @Test fun phoneBackgroundFollowsThePresetAndPreservesPlain() {
        assertEquals("dunes", PhoneBackground.resolve("theme", "dunes", "miqat_signature"))
        assertEquals("plain", PhoneBackground.resolve("theme", "solid", "miqat_signature"))
        assertEquals("miqat_signature", PhoneBackground.resolve("theme", null, "miqat_signature"))
        assertEquals("plain", PhoneBackground.resolve("plain", "dunes", "miqat_signature"))
    }

    @Test fun phoneBackgroundUsesTheSelectedPaletteOrRetainedPresetRecipe() {
        assertEquals("aurora", PhoneBackground.recipeTheme("aurora", "ember"))
        assertEquals("ember", PhoneBackground.recipeTheme("custom", "ember"))
        assertEquals("mihrab", PhoneBackground.recipeTheme("custom", "custom"))
        assertEquals("mihrab", PhoneBackground.recipeTheme("custom", "retired"))
        assertEquals("mihrab", PhoneBackground.recipeTheme("custom", null))
    }

    @Test fun carouselFillsBothEdges() {
        assertEquals(0, AppearanceCarousel.start(0, 7))
        assertEquals(2, AppearanceCarousel.start(3, 7))
        assertEquals(4, AppearanceCarousel.start(6, 7))
        assertEquals(0, AppearanceCarousel.start(1, 2))
    }
}
